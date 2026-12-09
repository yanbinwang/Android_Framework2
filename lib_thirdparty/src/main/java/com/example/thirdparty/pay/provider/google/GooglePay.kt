package com.example.thirdparty.pay.provider.google

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.example.common.event.EventCode.EVENT_PAY_CANCEL
import com.example.common.event.EventCode.EVENT_PAY_FAILURE
import com.example.common.event.EventCode.EVENT_PAY_SUCCESS
import com.example.common.network.repository.reqBodyOf
import com.example.common.network.repository.requestLayer
import com.example.common.network.repository.withHandling
import com.example.common.utils.builder.toast
import com.example.framework.utils.function.value.orFalse
import com.example.framework.utils.function.value.toNewList
import com.example.thirdparty.R
import com.example.thirdparty.pay.network.PayApi
import com.example.thirdparty.pay.provider.google.bean.ProductKind
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.launch

/**
 * 谷歌支付
 */
class GooglePay(private val activity: FragmentActivity) : LifecycleEventObserver {
    private var payJob: Job? = null
    private var resultJob: Job? = null
    private var targetPayIds = ArrayList<String>()

    init {
        activity.lifecycle.addObserver(this)
        resultJob = activity.lifecycleScope.launch(Main.immediate) {
            GoogleBilling.instance.purchaseFlow.collect { (result, purchases) ->
                when (result.responseCode) {
                    /**
                     * 谷歌购买流程回调正常返回
                     * 1) 传给后端校验 purchase.purchaseToken
                     * 2) 校验成功后：消耗 / acknowledge
                     */
                    BillingClient.BillingResponseCode.OK -> {
                        if (purchases.isEmpty()) {
                            handlePayResult(R.string.payFailure, 2)
                        } else {
                            payJob?.cancel()
                            payJob = flow {
                                var hasAnyMatch = false
                                val lastIndex = purchases.lastIndex
                                for(index in purchases.indices) {
                                    /**
                                     * purchase.products：这条订单对应的商品 id 列表（一笔订单可以包含多个商品）
                                     * targetPayIds.toSet()：本次拉起支付时，你记录下来要购买的商品 id 集合
                                     * intersect(...)：求交集，找两边都存在的 id
                                     * isNotEmpty()：交集不为空 → 说明这条订单里包含本次支付想要买的商品
                                     * shouldTrigger = true 代表：这条订单是刚刚这次支付触发的，符合条件，可以抛出支付成功事件；false 就是历史补偿订单，不抛成功事件，只做校验、consume/ack 结清
                                     */
                                    val purchase = purchases[index]
                                    val shouldTrigger = purchase.products.intersect(targetPayIds.toSet()).isNotEmpty()
                                    if (shouldTrigger) {
                                        hasAnyMatch = true
                                    }
                                    // 只有到最后一条，并且整批里面存在本次支付的商品，才传 true
                                    val passTrigger = (index == lastIndex) && hasAnyMatch
                                    handlePurchase(purchase, passTrigger)
                                }
                                emit(Unit)
                            }.withHandling({
                                handlePayResult(R.string.payFailure, 2)
                            }, {
                                targetPayIds.clear()
                            }).launchIn(activity.lifecycleScope)
                        }
                    }
                    // 用户取消
                    BillingClient.BillingResponseCode.USER_CANCELED -> {
                        handlePayResult(R.string.payCancel, 1)
                    }
                    // 其他错误
                    else -> {
                        handlePayResult(R.string.payFailure, 2)
                    }
                }
            }
        }
    }

    /**
     * 详情页专用：拉商品详情 + 同步扫描本地购买记录做补偿，返回是否存在候选订单 + 商品详情
     * 1) 只要本地查到包含当前商品 id 的订单，先临时锁购买按钮，提示正在核验
     * 2) 锁只是一个前置防护，防止用户同时发起新支付，而不是直接判定它是异常漏单
     * 3) 后续等 handlePurchase 走完后端校验，再修正最终状态
     *  (1) 如果是非消耗品、有效：保持按钮不可点击（已拥有）
     *  (2) 如果是消耗品，校验通过并且后续 consume 成功：下次进来标记消失，按钮放开
     *  (3) 如果后端判定无效（退款等）：解除锁定，按钮恢复可点击
     * @param productId 商品id
     * @param productType INAPP / SUBS
     */
    suspend fun suspendingLoadProductWithPurchaseSync(productId: String, productType: String): Pair<Boolean, ProductDetails?> {
        // 查询已购订单，用于补偿漏单
        val hasCandidatePurchase = suspendingQueryPurchases(productId, productType)
        // 本地缓存里存在一条包含这个商品 id 的 Purchase 记录
        val productDetails = suspendingProductDetails(productId, productType)
        // 返回结果
        return hasCandidatePurchase to productDetails
    }

    /**
     * 单品查询商品元数据（价格、offer、商品信息）
     * 只负责拉取谷歌商品信息，不做订单校验、补偿处理
     * @param productId 商品id
     * @param productType 商品类型：INAPP / SUBS
     * @return 成功返回商品详情；未找到/失败返回 null
     */
    suspend fun suspendingProductDetails(productId: String, productType: String): ProductDetails? {
        val list = suspendingProductDetails(listOf(productId), productType)
        return list?.firstOrNull()
    }

    /**
     * 批量查询商品元数据（价格、offer、商品信息）
     * 只负责拉取谷歌商品信息，不做订单校验、补偿处理
     * @param productIdList 商品id集合
     * @param productType 商品类型：INAPP / SUBS
     * @return 成功返回商品列表；失败返回 null；注意：传入的 id 不一定全部返回（地区不可售/下架会被过滤）
     */
    suspend fun suspendingProductDetails(productIdList: List<String>, productType: String): List<ProductDetails>? {
        val productDetailsResult = GoogleBilling.instance.queryProductDetails(productIdList, productType)
        return if (productDetailsResult.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            productDetailsResult.productDetailsList
        } else {
            null
        }
    }

    /**
     * 查询已购订单
     */
    suspend fun suspendingQueryPurchases(productId: String, productType: String): Boolean {
        var hasCandidatePurchase = false
        val (purchasesResult, purchaseList) = GoogleBilling.instance.queryPurchases(productType)
        if (purchasesResult.responseCode == BillingClient.BillingResponseCode.OK) {
            for (purchase in purchaseList) {
                if (purchase.products.contains(productId)) {
                    hasCandidatePurchase = true
                }
                handlePurchase(purchase)
            }
        }
        return hasCandidatePurchase
    }

    /**
     * 通过服务器校验这个商品的状态 (校验、consume/ack)
     * 1) UNSPECIFIED_STATE = 0：未知状态。一般是数据异常、老版本兼容、或者这个 Purchase 对象没有带上有效的状态值，业务上直接当成无效订单跳过就行
     * 2) PURCHASED = 1：已购买。代表资金确认到位，这笔订单真正完成。这时才可以走后端校验、发奖励、consume /acknowledge
     * 3) PENDING = 2：待处理。用户发起了支付请求、Play 生成订单记录，但钱还没确认到账。典型场景：现金充值、线下付款、运营商代扣这类非即时渠道
     */
    private suspend fun handlePurchase(purchase: Purchase, triggerPayEvent: Boolean = false) {
        // 不是已购买状态直接退出，PENDING / 其他状态不继续往下走 (不要在 PENDING 时做 acknowledge / consume)
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        // 后端订单校验
        val verifyResult = requestLayer({
            PayApi.instance.getGooglePurchaseVerifyApi(reqBodyOf("purchaseToken" to purchase.purchaseToken, "productIds" to purchase.products))
        }).data
        if (null == verifyResult) {
            if (triggerPayEvent) {
                handlePayResult(R.string.payFailure, 2)
            }
            return
        }
        /**
         *  valid == false：订单无效（退款、撤销），不能去 consume /ack
         *  alreadyHandled == true：已经发过奖励，业务上一般不再重复处理
         */
        if (!verifyResult.valid.orFalse || verifyResult.alreadyHandled.orFalse) return
        // 根据类型发起
        when (verifyResult.kind) {
            // 消耗品
            ProductKind.CONSUMABLE -> {
                consumePurchase(purchase, triggerPayEvent)
            }
            // 非消耗品
            ProductKind.NON_CONSUMABLE -> {
                acknowledgePurchase(purchase, triggerPayEvent)
            }
            // 订阅
            ProductKind.SUBSCRIPTION -> {
                if (verifyResult.isNewSubscription.orFalse) {
                    acknowledgePurchase(purchase, triggerPayEvent)
                } else {
                    // 续费：不需要 ack，后端校验有效未处理，按需决定要不要发成功 (如果续费是后端主动推送通知，客户端不需要在回调里弹成功，这里就要删掉这个 if (triggerPayEvent))
                    if (triggerPayEvent) handlePayResult(R.string.paySuccess, 0)
                }
            }
            else -> {}
        }
    }

    private suspend fun consumePurchase(purchase: Purchase, triggerPayEvent: Boolean) {
        handleBillingResult(GoogleBilling.instance.consumePurchase(purchase.purchaseToken), triggerPayEvent)
    }

    private suspend fun acknowledgePurchase(purchase: Purchase, triggerPayEvent: Boolean) {
        /**
         * isAcknowledged = true：这笔订单已经被你的 App 告知谷歌：我已经交付了权益
         * isAcknowledged = false：谷歌还没收到你的确认
         */
        if (!purchase.isAcknowledged) {
            handleBillingResult(GoogleBilling.instance.acknowledgePurchase(purchase.purchaseToken), triggerPayEvent)
        } else {
            // 已经 ack，后端校验有效未处理
            if (triggerPayEvent) handlePayResult(R.string.paySuccess, 0)
        }
    }

    /**
     * 发起支付,传入查询得到的类 queryProductDetails
     */
    fun launchPay(productDetails: ProductDetails, offerToken: String) {
        targetPayIds = arrayListOf(productDetails.productId)
        handlePayResult(R.string.payInitiate)
        /**
         * launchBillingFlow 返回的 BillingResult 只是拉起弹窗的结果，返回值不等于支付成功
         *  1) OK：购买弹窗成功弹出来了，用户还没点确认、也没付钱；
         *  2) 非 OK：拉起失败（地区、账号、权限、商品不可用等），不会进到后面的购买回调。
         */
        val result = GoogleBilling.instance.launchBillingFlow(activity, productDetails, offerToken)
        if (result?.responseCode != BillingClient.BillingResponseCode.OK) {
            handlePayResult(R.string.payFailure, 2)
        }
    }

    /**
     * queryProductDetails 方法获取的 productDetailsList 批量提取 productId/productType
     */
    fun launchPay(productDetailsList: List<ProductDetails>) {
        val paramsList = ArrayList<BillingFlowParams.ProductDetailsParams>()
        productDetailsList.forEach {
            val offerToken = when (it.productType) {
                BillingClient.ProductType.INAPP -> {
                    it.oneTimePurchaseOfferDetails?.offerToken
                }
                BillingClient.ProductType.SUBS -> {
                    it.subscriptionOfferDetails?.firstOrNull()?.offerToken
                }
                else -> {
                    null
                }
            }.orEmpty()
            paramsList.add(BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(it)
                .setOfferToken(offerToken)
                .build())
        }
        val targetIdList = productDetailsList.toNewList { it.productId }
        launchPay(paramsList, targetIdList)
    }

    fun launchPay(paramsList: List<BillingFlowParams.ProductDetailsParams>, targetIdList: ArrayList<String>) {
        targetPayIds = ArrayList(targetIdList)
        handlePayResult(R.string.payInitiate)
        val result = GoogleBilling.instance.launchBillingFlow(activity, paramsList)
        if (result?.responseCode != BillingClient.BillingResponseCode.OK) {
            handlePayResult(R.string.payFailure, 2)
        }
    }

    /**
     * 统一处理账单结果
     */
    private fun handleBillingResult(result: BillingResult, triggerPayEvent: Boolean) {
        if (triggerPayEvent) {
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePayResult(R.string.paySuccess, 0)
            } else {
                handlePayResult(R.string.payFailure, 2)
            }
        }
    }

    /**
     * 统一处理支付结果
     */
    private fun handlePayResult(resId: Int, type: Int = -1) {
        resId.toast()
        if (0 > type) targetPayIds.clear()
        when (type) {
            0 -> EVENT_PAY_SUCCESS.post()
            1 -> EVENT_PAY_CANCEL.post()
            2 -> EVENT_PAY_FAILURE.post()
        }
    }

    /**
     * 生命周期订阅
     */
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> {
                GoogleBilling.instance.startConnection()
            }
            Lifecycle.Event.ON_DESTROY -> {
                activity.lifecycle.removeObserver(this)
                payJob?.cancel()
                resultJob?.cancel()
                GoogleBilling.instance.endConnection()
            }
            else -> {}
        }
    }

}