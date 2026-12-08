package com.example.thirdparty.pay.provider.google.bean

data class PurchaseVerifyResultBean(
    val valid: Boolean? = null, // 订单整体是否有效
    val alreadyHandled: Boolean? = null, // 已经发过奖励，跳过
    val kind: ProductKind? = null, // 订单类型
    val isNewSubscription: Boolean? = null // 订阅是否首次购买
)

enum class ProductKind {
    CONSUMABLE, NON_CONSUMABLE, SUBSCRIPTION // 消耗品 / 非消耗品 / 订阅
}