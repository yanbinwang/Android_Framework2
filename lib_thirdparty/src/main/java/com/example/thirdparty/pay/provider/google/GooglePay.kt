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
import com.example.common.network.repository.requestAffair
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
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * 谷歌支付
 */
class GooglePay(private val activity: FragmentActivity) : LifecycleEventObserver {
    private var payJob: Job? = null
    private var billingJob: Job? = null
    private var purchaseResultJob: Job? = null
    private var targetPayIds = ArrayList<String>()
    private val shouldTrigger: Boolean
        get() = targetPayIds.isNotEmpty()

    init {
        activity.lifecycle.addObserver(this)
        purchaseResultJob = activity.lifecycleScope.launch(Main.immediate) {
            /**
             * 1) 本次 App 主动 launchPay，用户在 Play 弹窗完成支付 / 取消（你现在主要处理的流程）
             * 2) 跨设备完成支付：别的手机、网页端买了这个应用内商品，当前 App 在线，Play 会推送更新
             * 3) 延迟支付（PENDING）后续状态变更：现金、运营商代扣这类，之后资金确认到账，会再抛一次回调
             * 4) 订阅自动续费、续订、升级降级成功，Play 会推送购买更新
             * 5) App 冷启动之后，Play 服务主动同步待处理订单（有些版本会在 App 刚起来时推送）
             * 6) 退款、撤销订单部分场景也可能推送更新**（但退款更可靠还是后端定时校验）
             */
            GoogleBilling.instance.purchaseFlow.collect { (result, purchases) ->
                when (result.responseCode) {
                    /**
                     * 谷歌购买流程回调正常返回
                     * 1) 传给后端校验 purchase.purchaseToken
                     * 2) 校验成功后：消耗 / acknowledge
                     */
                    BillingClient.BillingResponseCode.OK -> {
                        if (purchases.isEmpty()) {
                            if (shouldTrigger) handlePayResult(R.string.payFailure, 2)
                        } else {
                            billingJob?.cancel()
                            billingJob = flow {
                                // 是否有交集 id
                                var hasAnyTarget = false
                                // 所有商品状态是否都回调成功
                                var allTargetOk = true
                                // 根据此次支付返回结果循环处理 (类似于 suspendingLoadProductWithPurchaseSync 内部调用 suspendingHasCandidatePurchase)
                                for (purchase in purchases) {
                                    // 校验商品状态
                                    val purchaseResult = suspendingPurchaseHandle(purchase)
                                    // 获取支付发起时候的 id 和谷歌支付返回的集合里的 id 的交集，找两边都存在的 id
                                    val isTarget = purchase.products.intersect(targetPayIds.toSet()).isNotEmpty()
                                    if (isTarget) {
                                        hasAnyTarget = true
                                        // 交集存在后，如果其中有一次商品状态获取不成功则整体标记为失败
                                        if (!purchaseResult) allTargetOk = false
                                    }
                                }
                                // 如果是主动 launchPay 那 shouldTrigger 一定是 true，此时再判断是否存在交集然后根据商品状态接口是否都成功来决定是否发送广播
                                if (shouldTrigger && hasAnyTarget) {
                                    if (allTargetOk) {
                                        handlePayResult(R.string.paySuccess, 0)
                                    } else {
                                        handlePayResult(R.string.payFailure, 2)
                                    }
                                }
                                emit(Unit)
                            }.withHandling({
                                if (shouldTrigger) handlePayResult(R.string.payFailure, 2)
                            }).launchIn(activity.lifecycleScope)
                        }
                    }
                    // 用户取消
                    BillingClient.BillingResponseCode.USER_CANCELED -> {
                        if (shouldTrigger) handlePayResult(R.string.payCancel, 1)
                    }
                    // 其他错误
                    else -> {
                        if (shouldTrigger) handlePayResult(R.string.payFailure, 2)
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
        // 查询 Play 本地缓存里是否存在一条包含这个商品 id 的 Purchase 记录 (hasCandidatePurchase = false → 没有本地匹配订单，按钮放开)
        val (hasCandidatePurchase, _) = suspendingHasCandidatePurchase(productId, productType)
        // 查询单品商品元数据（价格、offer、商品信息）
        val productDetails = suspendingProductDetails(productId, productType)
        /**
         * 返回结果 [true 只是「本地存在这条购买记录」，不等于一定不能买]
         * 消耗品：如果这条还没 consume，确实应该拦截；consume 成功后正常就不在列表里了；
         * 非消耗品：存在记录一般就是已拥有，拦截购买；
         * 订阅：要看业务策略，有的是存在有效订阅就引导去管理订阅，不是直接锁死；
         * 额外风险：这条记录虽然还在列表里，但后端校验是退款无效。此时现在的逻辑是：进详情先标记 hasCandidatePurchase = true，按钮先锁住，然后 suspendingPurchaseHandle 里面走后端校验，如果是无效订单，后端那边不会发放权益；但你这个函数返回的布尔值不会自动变回 false。
         */
        return hasCandidatePurchase to productDetails
    }

    /**
     * 当前商品 [productId] 是否存在本地购买记录（候选订单）同时批量对拿到的全部购买记录执行补偿结清逻辑
     * 仅本地判断，最终权益状态以服务器校验结果为准
     * @param runHandle 是否自动执行补偿结清逻辑（suspendingPurchaseHandle），默认 true
     * @return Pair：是否存在匹配订单，以及最后一条匹配到的 Purchase（没有则为 null）
     */
    suspend fun suspendingHasCandidatePurchase(productId: String, productType: String, runHandle: Boolean = true): Pair<Boolean, Purchase?> {
        var candidatePurchase: Purchase? = null
        val purchaseList = suspendingQueryPurchases(productType)
        if (!purchaseList.isNullOrEmpty()) {
            for (purchase in purchaseList) {
                if (purchase.products.contains(productId)) {
                    candidatePurchase = purchase
                }
                if (runHandle) {
                    suspendingPurchaseHandle(purchase)
                }
            }
        }
        return (candidatePurchase != null) to candidatePurchase
    }

    /**
     * 查询该 productType 下谷歌本地已购订单列表
     * 失败 / 非 OK 则返回 null
     */
    suspend fun suspendingQueryPurchases(productType: String): List<Purchase>? {
        val (purchasesResult, purchaseList) = GoogleBilling.instance.queryPurchases(productType)
        return if (handleBillingResult(purchasesResult)) {
            purchaseList
        } else {
            null
        }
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
        return if (handleBillingResult(productDetailsResult.billingResult)) {
            productDetailsResult.productDetailsList
        } else {
            null
        }
    }

    /**
     * 通过服务器校验商品的状态 (校验、consume/ack)
     * 1) 消耗品（INAPP 可消耗）
     *  校验成功、consumePurchase 成功之后，这条订单一般就不会再出现在后续 queryPurchasesAsync 的结果里了，下次进页面再扫，就找不到这条 purchase，hasCandidatePurchase 就是 false
     * 2) 非消耗品（INAPP 永久拥有）
     *  acknowledgePurchase 只是告诉谷歌：我已经交付权益了。它不会从 queryPurchases 列表消失，只要用户还拥有，每次查询都还能拿到，所以 hasCandidatePurchase 会一直是 true
     * 3) 订阅 SUBS
     *  有效订阅同样会持续出现在列表里；ack 只是首次订阅确认，ack 完不会消失。续费产生的记录也会按规则返回
     * purchaseState:
     *  (1) UNSPECIFIED_STATE = 0：未知状态。一般是数据异常、老版本兼容、或者这个 Purchase 对象没有带上有效的状态值，业务上直接当成无效订单跳过就行
     *  (2) PURCHASED = 1：已购买 [Play 返回购买流程完成]。代表资金确认到位，这笔订单真正完成。这时才可以走后端校验、发奖励、consume /acknowledge
     *  (3) PENDING = 2：待处理 [待付款 / 待确认，还没完成]。用户发起了支付请求、Play 生成订单记录，但钱还没确认到账。典型场景：现金充值、线下付款、运营商代扣这类非即时渠道
     * @return true：这条订单【校验通过 + 该做的谷歌结清动作也成功完成】
     *         false：这条订单不满足处理条件 / 校验失败 / 结清动作失败，算作这条处理失败
     */
    suspend fun suspendingPurchaseHandle(purchase: Purchase): Boolean {
        // 不是 [已购买] 状态直接退出，[PENDING (待处理) / UNSPECIFIED_STATE (未知)] 状态不继续往下走 (不要在 PENDING 时做 acknowledge / consume，优先以 Play 结果为准)
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return false
        /**
         * 后端订单校验 (后端判断这笔谷歌显示已购买的订单的状态，如果后端查到是未处理的，那么应用端调谷歌的 sdk 去处理)
         * 一笔 Purchase 对应的 purchaseToken 本身就是这一笔交易的凭证；如果是支持多商品一单的场景，purchase.products 里面会包含多个商品 id，共享同一个 purchaseToken
         */
        val purchaseVerify = requestLayer({
            PayApi.instance.getGooglePurchaseVerifyApi(reqBodyOf("purchaseToken" to purchase.purchaseToken, "productIds" to purchase.products))
        }).data ?: return false
        /**
         *  valid == false：订单无效（退款、撤销），不能去 consume /ack
         *  alreadyHandled == true：已经发过奖励，业务上一般不再重复处理
         */
        if (!purchaseVerify.valid.orFalse || purchaseVerify.alreadyHandled.orFalse) return false
        /**
         * 根据服务器返回的商品类型发起不同的 sdk 处理 (INAPP -> 消耗品/非消耗品 SUBS -> 订阅)
         *  金币、礼包 → 消耗品 → 后端告诉你走 consumePurchase
         *  永久解锁、去广告（一次性永久）→ 非消耗品 → 后端告诉你走 acknowledgePurchase
         */
        return when (purchaseVerify.kind) {
            // 消耗品 [ProductType.INAPP]
            ProductKind.CONSUMABLE -> {
                consumePurchase(purchase)
            }
            // 非消耗品 [ProductType.INAPP]
            ProductKind.NON_CONSUMABLE -> {
                acknowledgePurchase(purchase)
            }
            // 订阅 [ProductType.SUBS]
            ProductKind.SUBSCRIPTION -> {
                if (purchaseVerify.isNewSubscription.orFalse) {
                    acknowledgePurchase(purchase)
                } else {
                    // 续费：不需要 ack，后端校验有效未处理，按需决定要不要发成功 (如果续费是后端主动推送通知，客户端不需要在回调里弹成功，这里就要删掉这个 if (triggerPayEvent))
                    true
                }
            }
            else -> false
        }
    }

    /**
     * 消耗消耗品，同时完成确认；消耗之后这笔订单就可以再次购买
     */
    private suspend fun consumePurchase(purchase: Purchase): Boolean {
        return handleBillingResult(GoogleBilling.instance.consumePurchase(purchase.purchaseToken))
    }

    /**
     * 单纯确认交易，不消耗、不清除订单；用于非消耗品、订阅首购
     * isAcknowledged 一般不能拿来做业务判断；它只是谷歌侧的状态，不是业务结果
     */
    private suspend fun acknowledgePurchase(purchase: Purchase): Boolean {
//        /**
//         * isAcknowledged = true：这笔订单已经被 App 告知谷歌：我已经交付了权益，后端校验有效未处理
//         * isAcknowledged = false：谷歌还没收到确认
//         */
//        return if (!purchase.isAcknowledged) {
//            handleBillingResult(GoogleBilling.instance.acknowledgePurchase(purchase.purchaseToken))
//        } else {
//            // 已经 ack，后端校验有效未处理
//            true
//        }
        return handleBillingResult(GoogleBilling.instance.acknowledgePurchase(purchase.purchaseToken))
    }

    /**
     * 发起支付,传入查询需要的 productId / productType [列表页]
     */
    fun launchPay(productId: String, productType: String) {
        launchPay(listOf(productId), productType)
    }

    fun launchPay(productIdList: List<String>, productType: String) {
        payJob?.cancel()
        payJob = activity.lifecycleScope.launch(Main.immediate) {
            flow {
                val productDetailsResult = requestAffair {
                    GoogleBilling.instance.queryProductDetails(productIdList, productType)
                }
                if (handleBillingResult(productDetailsResult.billingResult)) {
                    val list = productDetailsResult.productDetailsList
                    if (list.isNullOrEmpty()) {
                        throw IllegalStateException("queryProductDetails ok, productDetailsList is null or empty")
                    }
                    emit(list)
                } else {
                    throw IllegalStateException("queryProductDetails billingResult not ok")
                }
            }.withHandling({
                handlePayResult(R.string.payFailure, 2)
            }).onStart {
                R.string.payInitiate.toast()
            }.collect {
                launchPay(it)
            }
        }
    }

    /**
     * 发起支付,传入查询得到的类 queryProductDetails [详情页]
     */
    fun launchPay(productDetails: ProductDetails, offerToken: String) {
        R.string.payInitiate.toast()
        targetPayIds = arrayListOf(productDetails.productId)
        /**
         * launchBillingFlow 返回的 BillingResult 只是拉起弹窗的结果，返回值不等于支付成功
         *  1) OK：购买弹窗成功弹出来了，用户还没点确认、也没付钱；
         *  2) 非 OK：拉起失败（地区、账号、权限、商品不可用等），不会进到后面的购买回调。
         */
        if (!handleBillingResult(GoogleBilling.instance.launchBillingFlow(activity, productDetails, offerToken))) {
            handlePayResult(R.string.payFailure, 2)
        }
    }

    /**
     * queryProductDetails 方法获取的 productDetailsList 批量提取 productId/productType [详情页]
     */
    fun launchPay(productDetailsList: List<ProductDetails>) {
        R.string.payInitiate.toast()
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
        targetPayIds = ArrayList(targetIdList)
        if (!handleBillingResult(GoogleBilling.instance.launchBillingFlow(activity, paramsList))) {
            handlePayResult(R.string.payFailure, 2)
        }
    }

    /**
     * 统一处理账单结果
     */
    private fun handleBillingResult(result: BillingResult?): Boolean {
        return result?.responseCode == BillingClient.BillingResponseCode.OK
    }

    /**
     * 统一处理支付结果
     */
    private fun handlePayResult(resId: Int, type: Int = -1) {
        targetPayIds.clear()
        resId.toast()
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
                billingJob?.cancel()
                purchaseResultJob?.cancel()
                GoogleBilling.instance.endConnection()
            }
            else -> {}
        }
    }

}