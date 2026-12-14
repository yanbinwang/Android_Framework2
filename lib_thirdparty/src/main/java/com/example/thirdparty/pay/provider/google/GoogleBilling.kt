package com.example.thirdparty.pay.provider.google

import androidx.fragment.app.FragmentActivity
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
import com.android.billingclient.api.PurchasesResult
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
 * 谷歌订单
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
 * 执行顺序:
 *  1) 商品列表、商品详情（图文、标题、权益、库存、分类）→ 后端
 *   谷歌不存你的业务介绍、图标、商品属于消耗还是非消耗、买了给什么奖励。这些全部由你自己服务返回
 *  2) 价格、可购买套餐、订阅优惠、offerToken → Google Play（queryProductDetails）
 *   这部分是谷歌的，因为价格要适配地区货币、税率、优惠套餐、试用
 *   不是说 “详情页购买清单全是谷歌”：商品条目本身由你后端给，谷歌只负责拉【售卖参数】。
 *   比如购物车有 3 个商品，后端告诉你这三个可以买；你再拿这三个 productId 批量去谷歌拿价格和 offer，然后拉起支付。
 *  3) 拉起支付弹窗、交易流程、扣款、订单凭证 → Google Play
 *   调用 launchBillingFlow，弹出 Play 原生支付窗口，用户在谷歌这边完成付款
 *  4) 订单校验、发权益、标记已发放、退款对账 → 你的后端 + Google Developer API
 *    客户端拿到 purchaseToken 传给后端；后端再调用谷歌服务端接口核验这笔订单真伪，再发放奖励
 */
class GoogleBilling private constructor() {
    private val context = BaseApplication.instance.applicationContext
    private val billingClient = BillingClient.newBuilder(context)
        .setListener { billingResult, purchasesList ->
            // 统一分发购买结果，用 Flow 或者回调转发给业务页
            _purchaseFlow.tryEmit(PurchasesResult(billingResult, purchasesList.orEmpty()))
        }
        /**
         * 开启待处理购买 (有些支付方式不是即时扣款成功：比如现金充值、线下付款、运营商代扣，用户发起购买之后，状态先变成 PENDING，等后续渠道确认收钱了，订单才真正完成)
         * 1) 如果不开启这个，这类 pending 订单不会正常通知你
         * 2) 海外部分地区、部分支付渠道会出现这个状态，不开启会丢单
         */
        .enablePendingPurchases(
            /**
             * 1) 收到 PurchasesUpdatedListener 回调时，购买结果不一定是立刻成功；要判断购买状态，pending 状态不能直接发奖励，等后续谷歌回调更新成已完成
             * 2) 就算开启了，大部分信用卡支付还是即时完成，不会进 pending
             * 3) 如果产品只有订阅，理论上可以不写 enableOneTimeProducts()；但绝大多数海外内购 App 直接带上更稳妥
             */
            PendingPurchasesParams.newBuilder()
                // 启用一次性商品的待处理购买支持
                .enableOneTimeProducts()
                .build())
        // 开启自动重连
        .enableAutoServiceReconnection()
        .build()
    // 分发购买结果
    private val _purchaseFlow = MutableSharedFlow<PurchasesResult>()
    private var connectState = ConnectState.IDLE
    // 全局订单回调 flow
    val purchaseFlow: SharedFlow<PurchasesResult> = _purchaseFlow

    // 连接状态
    private enum class ConnectState { IDLE, CONNECTING, CONNECTED, DISCONNECTED }

    companion object {
        val instance by lazy { GoogleBilling() }
    }

    /**
     * 1) 新版 Billing 有自动重连机制，不需要在 onBillingServiceDisconnected 里面立刻死循环重连
     * 2) 保守稳妥写法：业务要发起查商品 / 拉起支付前，先判断是否 isReady，没就绪再触发连接，也就是文档说的「下一次请求时再重连」
     * 3) onBillingSetupFinished 只是连接回调，不建议把业务查询、拉起支付直接写死在这里。更好的方式：连接成功之后，外部挂起的业务请求继续往下跑
     */
    fun startConnection() {
        if (connectState == ConnectState.CONNECTING || connectState == ConnectState.CONNECTED) return
        connectState = ConnectState.CONNECTING
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connectState = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    // BillingClient 已经就绪。你可以在这里发起查询购买订单等操作
                    ConnectState.CONNECTED
                } else {
                    ConnectState.DISCONNECTED
                }
            }

            override fun onBillingServiceDisconnected() {
                /**
                 * 如果开启了库自带的自动重连，这里可以留空（不做任何处理），由结算库自己负责重试。你仍然可以在这里做一些不需要重试的任务，例如打日志、更新 UI 展示“已断开”状态
                 * 如果没有开启自动重连，则应当等到下一次要调用支付相关能力时，再调用 startConnection() 尝试重新建立连接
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
     * 批量查询谷歌商品售卖元数据（价格、套餐、offer 等）
     * 可用于商品列表、购买弹窗、商品详情页展示
     * @param productIdList 商品id列表
     * @param productType INAPP / SUBS
     *  1) ProductType.INAPP：一次性商品（one-time product）
     *   消耗型：金币、道具，买完可以再买，成功后要 consumeAsync
     *   非消耗型：解锁永久功能、去广告，买一次永久拥有，成功后要 acknowledgePurchaseAsync
     *   不是订阅、不会自动扣费
     *  2) ProductType.SUBS：订阅（subscription）
     *   按月 / 按年自动续费，有试用、优惠套餐
     *   不能用 consume；首次订阅成功后同样需要 acknowledgePurchaseAsync
     *   有单独的 subscriptionOfferDetails 拿价格、周期、优惠
     * @return ProductDetailsResult 包含查询成功的商品列表，以及 Play 过滤掉的（下架、地区不可售等）商品信息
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
     * 主动查询已购订单用于补偿漏单 (按 productType 这个类型去拉该类型下全部已购记录)
     * 当前 Play 账号、当前 App，该 productType 下，Play 还认为需要给到客户端的购买，不是刚点购买、刚回调的新订单，是谷歌本地缓存里留存下来的历史订单
     * @param productType INAPP / SUBS
     * @param includeSuspendedSubscriptions 查询订阅的时候，把 “已暂停的订阅” 也一并返回；false 就不返回这些暂停订阅
     * 1) queryProductDetails：拿到价格、offerToken，用来展示商品、后面拉起支付
     * 2) queryPurchases（INAPP、SUBS 分开查）：对账，不是用来拦截购买按钮；用户仍然可以正常点购买
     *    (1) 查到 PENDING：给用户提示 “还有一笔待确认付款，等待支付完成”，记录这条 purchaseToken，不发奖励；后续靠下一次 queryPurchases 或者回调看它有没有变成 PURCHASED
     *    (2) 查到 PURCHASED：进入统一处理流程（后端校验 → 发权益 → 后端优先 consume /acknowledge）；
     *         如果是已经正常确认发放过的订单，后端数据库识别到，直接跳过；
     *         如果是订阅，还要区分：有效订阅、暂停订阅、过期订阅；暂停订阅只提示，不给权益；
     *    (3) 已经消耗 / 已确认并且后端已经发过奖励的，直接跳过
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

    /**
     * 拉起购买
     * @param activity 前台 Activity
     * @param productDetails 前面查到的商品
     * @param offerToken 一次性商品 / 订阅对应的 offerToken
     * @return launchBillingFlow 的同步返回（仅代表弹窗是否成功唤起）
     * // 拿 offerToken 的参考
     * // INAPP 一次性商品
     * val oneTimeOffer = pd.oneTimePurchaseOfferDetails
     * val offerToken = oneTimeOffer?.offerToken
     * // SUBS 订阅商品 (具有多个优惠方案，遍历)
     * val subsOffers = pd.subscriptionOfferDetails.orEmpty()
     * val offerToken = subsOffers.firstOrNull()?.offerToken
     */
    fun launchBillingFlow(activity: FragmentActivity, productDetails: ProductDetails, offerToken: String): BillingResult? {
        return launchBillingFlow(activity, listOf(
                BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(productDetails)
                    .setOfferToken(offerToken)
                    .build()))
    }

    fun launchBillingFlow(activity: FragmentActivity, paramsList: List<BillingFlowParams.ProductDetailsParams>): BillingResult? {
        if (!isReady()) return null
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(paramsList)
            .build()
        return billingClient.launchBillingFlow(activity, flowParams)
    }

    /**
     * 谷歌支付是否构建成功
     */
    fun isReady(): Boolean {
        return billingClient.isReady
    }

}