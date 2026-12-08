package com.example.thirdparty.pay.network

import com.example.common.network.factory.RetrofitFactory
import com.example.common.network.repository.ApiResponse
import com.example.thirdparty.pay.provider.google.bean.PurchaseVerifyResultBean
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * author:wyb
 * 充值接口类
 */
interface PayApi {

    companion object {
        val instance by lazy { RetrofitFactory.instance.createByServer(PayApi::class.java) }
    }

    /**
     * 获取谷歌支付接口
     */
    @POST("order/continuePay")
    suspend fun getGooglePurchaseVerifyApi(@Body body: RequestBody): ApiResponse<PurchaseVerifyResultBean>

}