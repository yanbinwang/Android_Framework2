package com.example.thirdparty.pay.provider.google.bean

import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase

// 购买结果包装，用于 flow 分发
data class PurchaseResultBean(
    val billingResult: BillingResult,
    val purchases: List<Purchase>?
)

// 连接状态
enum class ConnectState { IDLE, CONNECTING, CONNECTED, DISCONNECTED }