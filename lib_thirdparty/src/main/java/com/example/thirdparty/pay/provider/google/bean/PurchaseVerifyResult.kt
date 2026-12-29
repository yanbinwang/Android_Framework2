package com.example.thirdparty.pay.provider.google.bean

data class PurchaseVerifyResultBean(
    val valid: Boolean? = null, // 订单整体是否有效
    val alreadyHandled: Boolean? = null, // 已经发过奖励，跳过
    val kind: ProductKind? = null, // 订单类型
    val isNewSubscription: Boolean? = null // 订阅是否首次购买
)

/**
 * 1) CONSUMABLE：INAPP 里的消耗品 → 走 consume (可以反复买，买完消耗掉、之后还能再买。比如金币、礼包、体力。购买后调用 consumePurchase，消耗成功这条记录就不再常驻，下次还能下单)
 * 2) NON_CONSUMABLE：INAPP 里的永久一次性商品 → 走 acknowledge (一次性购买、永久生效，不能重复买。比如去广告、永久解锁某个关卡。调用 acknowledgePurchase，记录保留在谷歌本地，以后查询一直能查到)
 * 3) SUBSCRIPTION：谷歌订阅（ProductType.SUBS）→ 逻辑不一样：只在新订阅才 ack，续费不 ack (按时长自动续费，会员这类。规则独立：首购需要 ack；续费一般不用客户端 ack，由后端 webhook 处理)
 */
enum class ProductKind {
    CONSUMABLE, NON_CONSUMABLE, SUBSCRIPTION // 消耗品 / 非消耗品 / 订阅
}