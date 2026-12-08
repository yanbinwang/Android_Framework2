package com.example.thirdparty.pay.provider.google

import android.app.Activity
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResult
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.example.common.BaseApplication
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * 谷歌订单支付
 * https://developer.android.google.cn/google/play/billing/getting-ready?hl=zh-cn&authuser=0
 * https://developer.android.google.cn/google/play/billing/integrate?hl=zh-cn&authuser=0#kotlin_2
 *
 * 1) 进详情页：并行请求后端详情 + queryProductDetails（拿到 ProductDetails、价格、offerToken）
 * 2) 用户点击购买：调用 launchBillingFlow 拉起谷歌支付弹窗
 *     同步返回失败：直接提示，结束
 *     同步返回 OK：只是弹窗起来了，等待回调
 * 3) 用户在 Play 里面付款 / 取消：触发 PurchasesUpdatedListener
 *     (1) USER_CANCELED：用户关掉，结束
 *     (2) OK 并且有 Purchase：
 *       如果是 PENDING 状态：先不处理，等后续更新或者下次 queryPurchasesAsync 补偿
 *       正常成功：传给后端校验、发奖励；成功后再 consume / acknowledge
 *     (3) 其他错误：提示失败
 * 4) 补偿兜底：App 启动、进入充值模块时，跑一次 queryPurchasesAsync，把漏掉的订单补处理
 *
 * // 第一步：先拉同类型本地购买记录及是否包含当前详情页商品
 * val (br, purchaseList) = GoogleBilling.instance.queryPurchases(productType)
 * var hasCandidatePurchase = false
 * // 本次查询购买记录成功
 * if (br.responseCode == BillingClient.BillingResponseCode.OK) {
 *     if (purchase.products.contains(targetProductId)) {
 *          hasCandidatePurchase = true
 *     }
 *     for (purchase in purchaseList) {
 *        handlePurchase(purchase)
 *     }
 * }
 * // 第二步：照常拉商品详情展示
 * if(!hasCandidatePurchase) {
 *   val productDetailResult = runCatching {
 *      GoogleBilling.instance.queryProductDetails(targetProductId, productType)
 *   }
 *   // 填充 productDetails、处理商品展示、价格等
 * }
 *
 * /**
 *  * 详情页 onResume 调用：按商品类型查购买记录，补单 + 顺带判断 UI
 *  * @param targetProductId 当前详情页商品 id
 *  * @param productType GoogleBilling.ProductType INAPP / SUBS
 *  */
 * fun loadPurchaseForDetail(targetProductId: String, productType: String) {
 *   viewModelScope.launch {
 *     runCatching {
 *      val (billingResult, purchaseList) = GoogleBilling.instance.queryPurchases(productType)
 *      if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
 *        return@launch
 *      }
 *      for (purchase in purchaseList) {
 *        handlePurchase(purchase)
 *        val match = purchase.products.contains(targetProductId)
 *        if (match) {
 *          // 不要在这里直接标记已拥有，等 handlePurchase 后端返回有效后再更新 UI
 *        }
 *      }
 *    }.onFailure {
 *      // 日志
 *    }
 *  }
 * }
 *     /**
 *      * 监听 purchaseFlow（回调分支，支付成功后进来）
 *      * 在 Fragment/Activity 里 collect 调用
 *      */
 * fun collectPurchaseFlow() {
 *   viewModelScope.launch {
 *     GoogleBilling.instance.purchaseFlow.collect { result ->
 *       val code = result.billingResult.responseCode
 *       when (code) {
 *         BillingClient.BillingResponseCode.OK -> {
 *           result.purchases?.forEach { purchase ->
 *             handlePurchase(purchase)
 *           }
 *         }
 *         BillingClient.BillingResponseCode.USER_CANCELED -> {
 *           // 通知页面：用户取消
 *         }
 *       else -> {
 *         // 其他失败提示
 *        }
 *      }
 *    }
 *  }
 * }
 */
class GoogleBilling private constructor() {
    private val context = BaseApplication.instance.applicationContext
    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        // 统一分发购买结果，用 Flow 或者回调转发给业务页
        _purchaseFlow.tryEmit(PurchaseResult(billingResult, purchases))
    }
    private val billingClient = BillingClient.newBuilder(context)
        .setListener(purchasesUpdatedListener)
        /**
         * 有些支付方式不是即时扣款成功：比如现金充值、线下付款、运营商代扣，用户发起购买之后，状态先变成 PENDING，等后续渠道确认收钱了，订单才真正完成。
         * 1) 如果不开启这个，这类 pending 订单不会正常通知你
         * 2) 海外部分地区、部分支付渠道会出现这个状态，不开启会丢单
         */
        .enablePendingPurchases(
            /**
             * 1) 收到 PurchasesUpdatedListener 回调时，购买结果不一定是立刻成功；要判断购买状态，pending 状态不能直接发奖励，等后续谷歌回调更新成已完成
             * 2) 就算开启了，大部分信用卡支付还是即时完成，不会进 pending
             * 3) 如果产品只有订阅，理论上可以不写 enableOneTimeProducts()；但绝大多数海外内购 App 直接带上，更稳妥
             */
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts() // 启用一次性商品的待处理购买支持
                .build()
        ) // 开启待处理购买
        .enableAutoServiceReconnection() // 开启自动重连
        .build()
    private var connectState = ConnectState.IDLE
    // 分发购买结果
    private val _purchaseFlow = MutableSharedFlow<PurchaseResult>()
    val purchaseFlow: SharedFlow<PurchaseResult> = _purchaseFlow
    // 连接状态
    enum class ConnectState { IDLE, CONNECTING, CONNECTED, DISCONNECTED }

    // 购买结果包装，用于 flow 分发
    data class PurchaseResult(
        val billingResult: BillingResult,
        val purchases: List<Purchase>?
    )

    companion object {
        val instance by lazy { GoogleBilling() }
    }

    /**
     * 1) 新版 Billing 有自动重连机制，不需要在 onBillingServiceDisconnected 里面立刻死循环重连
     * 2) 保守稳妥写法：业务要发起查商品 / 拉起支付前，先判断是否 isReady，没就绪再触发连接，也就是文档说的「下一次请求时再重连」
     * 3) onBillingSetupFinished 只是连接回调，不建议把业务查询、拉起支付直接写死在这里。更好的方式：连接成功之后，外部挂起的业务请求继续往下跑。
     */
    fun startConnection() {
        if (connectState == ConnectState.CONNECTING || connectState == ConnectState.CONNECTED) return
        connectState = ConnectState.CONNECTING
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connectState = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    // BillingClient 已经就绪。你可以在这里发起查询购买订单等操作。
                    ConnectState.CONNECTED
                } else {
                    ConnectState.DISCONNECTED
                }
            }

            override fun onBillingServiceDisconnected() {
                /**
                 * 如果开启了库自带的自动重连，这里可以留空（不做任何处理），由结算库自己负责重试。你仍然可以在这里做一些不需要重试的任务，例如打日志、更新 UI 展示“已断开”状态。
                 * 如果没有开启自动重连，则应当等到下一次要调用支付相关能力时，再调用 startConnection() 尝试重新建立连接。
                 */
                connectState = ConnectState.DISCONNECTED
            }
        })
    }

    fun endConnection() {
        billingClient.endConnection()
        connectState = ConnectState.DISCONNECTED
    }

    /**
     * 展示可供购买的商品 (与 Google Play 建立连接后，查询可售的商品并将其展示给用户)
     * @param productIdList 商品id列表
     * @param productType INAPP / SUBS
     *  1) ProductType.INAPP：一次性商品（one-time product）
     *   消耗型：金币、道具，买完可以再买，成功后要 consumeAsync
     *   非消耗型：解锁永久功能、去广告，买一次永久拥有，成功后要 acknowledgePurchaseAsync
     *   不是订阅、不会自动扣费
     *  2) ProductType.SUBS：订阅（subscription）
     *   按月 / 按年自动续费，有试用、优惠套餐
     *   不能用 consume；成功后同样需要 acknowledgePurchaseAsync
     *   有单独的 subscriptionOfferDetails 拿价格、周期、优惠
     * @return 成功列表 + 未获取到的商品列表
     *
     * val result: ProductDetailsResult = billingClient.queryProductDetails(params)
     * if (result.billingResult.responseCode == BillingResponseCode.OK) {
     *     val list = result.productDetailsList.orEmpty()
     *     for (pd in list) {
     *         // 处理 INAPP / SUBS 价格信息
     *     }
     * } else {
     *     val debugMsg = result.billingResult.debugMessage
     *     // 整体查询失败
     * }
     *  billingResult：整批请求的结果码和调试信息
     *  productDetailsList：成功拿到的商品集合，可空
     */
    suspend fun queryProductDetails(productIdList: List<String>, productType: String): ProductDetailsResult {
        val productList = productIdList.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(productType)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()
        return withContext(IO) {
            billingClient.queryProductDetails(params)
        }
    }

    suspend fun queryProductDetails(productId: String, productType: String): ProductDetailsResult {
        return queryProductDetails(listOf(productId), productType)
    }

    /**
     * 主动查询已购订单，用于补偿漏单 (按 productType 这个类型去拉该类型下全部已购记录)
     * 不是刚点购买、刚回调的新订单，是谷歌本地缓存里留存下来的历史订单
     * @param productType INAPP / SUBS
     * @param includeSuspendedSubscriptions 查询订阅的时候，把 “已暂停的订阅” 也一并返回；false 就不返回这些暂停订阅
     * 1) queryProductDetails：拿到价格、offerToken，用来展示商品、后面拉起支付
     * 2) queryPurchases（INAPP、SUBS 分开查）：对账，不是用来拦截购买按钮；用户仍然可以正常点购买
     *    (1) 查到 PENDING：给用户提示 “还有一笔待确认付款，等待支付完成”，记录这条 purchaseToken，不发奖励；后续靠下一次 queryPurchases 或者回调看它有没有变成 PURCHASED
     *    (2) 查到 PURCHASED：进入统一处理流程（后端校验 → 发权益 → 后端优先 consume /acknowledge）；
     *       如果是已经正常确认发放过的订单，后端数据库识别到，直接跳过；
     *       如果是订阅，还要区分：有效订阅、暂停订阅、过期订阅；暂停订阅只提示，不给权益；
     *    (3) 已经消耗 / 已确认并且后端已经发过奖励的，直接跳过。
     */
    suspend fun queryPurchases(productType: String, includeSuspendedSubscriptions: Boolean = false): Pair<BillingResult, List<Purchase>> = suspendCancellableCoroutine { cont ->
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(productType)
            .apply {
                if (productType == BillingClient.ProductType.SUBS) {
                    includeSuspendedSubscriptions(includeSuspendedSubscriptions)
                }
            }
            .build()
        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            cont.resume(billingResult to purchases)
        }
    }

    /**
     * 消耗型商品（金币、礼包），可以重复购买 [处理 queryPurchases 查到的订单，也可以处理 PurchasesUpdatedListener 回调进来的订单，两者共用一套逻辑]
     */
    suspend fun consumePurchase(purchaseToken: String): BillingResult = suspendCancellableCoroutine { cont ->
        val params = ConsumeParams.newBuilder()
            .setPurchaseToken(purchaseToken)
            .build()
        billingClient.consumeAsync(params) { br, _ ->
            cont.resume(br)
        }
    }

    /**
     * 非消耗商品、订阅首次新购，需要确认；订阅续费不用确认 [处理 queryPurchases 查到的订单，也可以处理 PurchasesUpdatedListener 回调进来的订单，两者共用一套逻辑]
     */
    suspend fun acknowledgePurchase(purchaseToken: String): BillingResult = suspendCancellableCoroutine { cont ->
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchaseToken)
            .build()
        billingClient.acknowledgePurchase(params) { br ->
            cont.resume(br)
        }
    }

//    data class PurchaseVerifyResult(
//        val valid: Boolean,
//        val alreadyHandled: Boolean, // 已经发过奖励，跳过
//        val kind: ProductKind,
//        val isNewSubscription: Boolean // 订阅是否首次购买
//    )
//
//    enum class ProductKind {
//        CONSUMABLE, NON_CONSUMABLE, SUBSCRIPTION // 消耗品 / 非消耗品 / 订阅
//    }
//    // 通过服务器校验这个商品的状态
//    suspend fun handlePurchase(purchase: Purchase,targetProductId:String){
//        // PURCHASED：已经扣款成功，正常购买完成
//        // PENDING：待支付（比如线下付款、余额充值、等待用户确认付款，钱还没扣下来）
//        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
//            if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
//                // 简单提示：待确认订单，等后续
//                "存在待确认订单，请稍后".toast()
//            }
//            return
//        }
//        // 发给后端校验 + 幂等
//        val verifyResult = payApi.verifyGooglePurchase(
//            purchaseToken = purchase.purchaseToken,
//            productIds = purchase.products
//        )
//        if (!verifyResult.valid || verifyResult.alreadyHandled) return
//        // 后端已经发完奖励，再做收尾（客户端兜底模式）
//        when (verifyResult.kind) {
//            ProductKind.CONSUMABLE -> {
//                val br = consumePurchase(purchase.purchaseToken)
//                // 这里可以判断 br.responseCode，记录日志/重试
//            }
//            ProductKind.NON_CONSUMABLE -> {
//                if (!purchase.isAcknowledged) {
//                    acknowledgePurchase(purchase.purchaseToken)
//                }
//            }
//            ProductKind.SUBSCRIPTION -> {
//                // 订阅续费不需要 acknowledge；只有新购且未确认才确认
//                if (verifyResult.isNewSubscription && !purchase.isAcknowledged) {
//                    acknowledgePurchase(purchase.purchaseToken)
//                }
//            }
//        }
//    }

    /**
     * 拉起购买
     * @param activity 前台 Activity
     * @param productDetails 前面查到的商品
     * @param offerToken 一次性商品 / 订阅对应的 offerToken
     * @return launchBillingFlow 的同步返回（仅代表弹窗是否成功唤起）
     *
     * viewModelScope.launch {
     *     GoogleBilling.instance.purchaseFlow.collect { result ->
     *         val code = result.billingResult.responseCode
     *         when (code) {
     *             BillingResponseCode.OK -> {
     *                 result.purchases?.forEach { purchase ->
     *                     // 1) 传给后端校验 purchase.purchaseToken
     *                     // 2) 校验成功后：消耗 / acknowledge
     *                 }
     *             }
     *             BillingResponseCode.USER_CANCELED -> {
     *                 // 用户取消
     *             }
     *             else -> {
     *                 // 其他错误
     *             }
     *         }
     *     }
     * }
     * // 用户点击购买，主线程执行
     * val pd: ProductDetails = ...
     * val token: String = ...
     * val launchResult = GoogleBilling.instance.launchBillingFlow(activity, pd, token)
     * if (launchResult.responseCode != BillingResponseCode.OK) {
     *     // 拉起弹窗失败，直接提示
     * }
     * // 拿 offerToken 的参考
     * // INAPP
     * val oneTimeOffer = pd.oneTimePurchaseOfferDetails
     * val offerToken = oneTimeOffer?.offerToken
     * // SUBS
     * val subsOffers = pd.subscriptionOfferDetails.orEmpty()
     * val offerToken = subsOffers.firstOrNull()?.offerToken
     */
    fun launchBillingFlow(activity: Activity, productDetails: ProductDetails, offerToken: String): BillingResult? {
        if (!isReady()) return null
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
            .setOfferToken(offerToken)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        // 要求主线程调用
        return billingClient.launchBillingFlow(activity, flowParams)
    }

    /**
     * 谷歌支付是否构建成功
     */
    fun isReady(): Boolean {
        return billingClient.isReady
    }

}