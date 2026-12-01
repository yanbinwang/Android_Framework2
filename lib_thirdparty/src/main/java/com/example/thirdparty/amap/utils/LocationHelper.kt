package com.example.thirdparty.amap.utils

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.amap.api.location.AMapLocation
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.amap.api.location.AMapLocationListener
import com.amap.api.maps.model.LatLng
import com.example.common.config.Constants.APPLICATION_NAME
import com.example.common.utils.DataStringCache
import com.example.common.utils.builder.toast
import com.example.common.utils.function.ActivityResultRegistrar
import com.example.common.utils.function.string
import com.example.common.utils.toJson
import com.example.common.utils.toObj
import com.example.common.widget.dialog.AppDialog
import com.example.framework.utils.builder.TimerBuilder.Companion.schedule
import com.example.framework.utils.function.value.orFalse
import com.example.thirdparty.R
import com.example.thirdparty.utils.NotificationUtil.NOTIFY_ID_LOCATION
import com.example.thirdparty.utils.NotificationUtil.builder
import kotlinx.coroutines.Job

/**
 *  Created by wangyanbin
 *  定位必须具备定位权限，否则定位失败，可以不开gps会走网络定位
 *  1) 先实现回调 (页面ActivityResultRegistrar传入)
 *  2) key文件一定要校准 (https://lbs.amap.com/api/)
 *  3) 选择3d地图定位套件 (https://lbs.amap.com/api/android-sdk/download)
 */
class LocationHelper(private val activity: FragmentActivity, registrar: ActivityResultRegistrar) : AMapLocationListener, LifecycleEventObserver {
    private var isLocating = false
    private val retryDelay = 8000L
    private var locateTimeoutJob: Job? = null
    private var listener: OnLocationListener? = null
    private var locationClient: AMapLocationClient? = null
    private val resultLauncher = registrar.registerResult { listener?.onGpsSetting(it.resultCode == Activity.RESULT_OK) }
    private val locationManager by lazy { activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager }

    companion object {
        // 经纬度json->默认杭州
        private const val AMAP_JSON = "{latitude:30.2780010000,longitude:120.1680690000}"
        private const val AMAP_LATLNG = "amap_latlng"
        internal val aMapLatLng = DataStringCache(AMAP_LATLNG, AMAP_JSON)
    }

    init {
        activity.lifecycle.addObserver(this)
        // 初始化定位
        try {
            locationClient = AMapLocationClient(activity)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // 设置定位监听
        locationClient?.setLocationListener(this)
        // 初始化定位参数
        val aMapLocationClientOption = AMapLocationClientOption().apply {
            // 设置定位模式为高精度模式，Battery_Saving为低功耗模式，Device_Sensors是仅设备模式
            locationMode = AMapLocationClientOption.AMapLocationMode.Hight_Accuracy
            // 设置是否gps优先，只在高精度模式下有效
            isGpsFirst = true
            // 设置定位场景为出行
            locationPurpose = AMapLocationClientOption.AMapLocationPurpose.SignIn
            // 设置定位间隔,单位毫秒,默认为2000ms
            interval = 1000
            // true 表示允许外界在定位 SDK 通过 GPS 定位时模拟位置，false 表示不允许模拟 GPS 位置(签到打卡场景，这个开关打开是允许模拟位置注入，风控上很容易出问题)
            isMockEnable = true
            // 设置是否返回方向角(取值范围：【0，360】，其中0度表示正北方向，90度表示正东，180度表示正南，270度表示正西)
            isSensorEnable = true
            // 启动定位时SDK会返回最近3s内精度最高的一次定位结果（+）如果设置其为true，setOnceLocation(boolean b)接口也会被设置为true，反之不会，默认为false
            isOnceLocationLatest = true
            // 请求超时时间，单位是毫秒，默认30000毫秒，建议超时时间不要低于8000毫秒
            httpTimeOut = retryDelay
            // 开启地址解析
            isNeedAddress = true
        }
        // 设置定位参数
        locationClient?.setLocationOption(aMapLocationClientOption)
        // 启动后台定位，第一个参数为通知栏 ID，建议整个 APP 使用一个
        locationClient?.enableBackgroundLocation(NOTIFY_ID_LOCATION, activity.builder(title = APPLICATION_NAME, text = string(R.string.mapLocationLoading)).build())
    }

    override fun onLocationChanged(aMapLocation: AMapLocation?) {
        if (aMapLocation != null && aMapLocation.errorCode == AMapLocation.LOCATION_SUCCESS) {
//            // 风控，识别虚拟定位
//            val isMock = aMapLocation.isMock
            aMapLatLng.set(LatLng(aMapLocation.latitude, aMapLocation.longitude).toJson().orEmpty())
            // 部分地区可能地址取到为空，直接赋值一个未获取地址的默认显示文案
            if (aMapLocation.address.isNullOrEmpty()) aMapLocation.address = string(R.string.mapLocationEmpty)
            listener?.onLocationChanged(aMapLocation, true)
        } else {
            aMapLatLng.get().toObj(LatLng::class.java) ?: aMapLatLng.set(AMAP_JSON)
            listener?.onLocationChanged(null, false)
        }
        stop()
    }

    /**
     * 开始定位(高德的isStart取到的不是实时的值,直接调取开始或停止内部api会做判断)
     * 必须具备定位权限,不区分安卓版本！用于打卡，签到，地图矫正
     */
    fun start() {
        if (isLocating) {
            R.string.mapLocationProcessing.toast()
            return
        }
        isLocating = true
        locateTimeoutJob?.cancel()
        locateTimeoutJob = activity.schedule({
            isLocating = false
        }, retryDelay)
        try {
            locationClient?.startLocation()
        } catch (e: Exception) {
            e.printStackTrace()
            listener?.onLocationChanged(null, false)
            isLocating = false
            locateTimeoutJob?.cancel()
        }
    }

    /**
     * 停止定位，在页面OnDestroy调用
     */
    fun stop() {
        // 关闭后台定位，参数为true时会移除通知栏，为false时不会移除通知栏，但是可以手动移除
        locationClient?.disableBackgroundLocation(true)
        // 结束定位(高德的isStart取到的不是实时的值,直接调取开始或停止内部api会做判断)
        locationClient?.stopLocation()
        // 清空消息
        isLocating = false
        // 清空事务
        locateTimeoutJob?.cancel()
    }

    /**
     * 释放，销毁定位客户端调用
     */
    fun destroy() {
        stop()
        locationClient?.unRegisterLocationListener(this)
        locationClient?.onDestroy()
        locationClient = null
    }

    /**
     * 跳转设置gps
     */
    fun settingGps(mDialog: AppDialog? = null): Boolean {
        // 判断GPS模块是否开启，如果没有则开启
        val isLocationEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager?.isLocationEnabled
        } else {
            locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.orFalse
        if (!isLocationEnabled) {
            mDialog
                ?.setParams(string(R.string.hint), string(R.string.mapGps), string(R.string.mapGpsGoSetting), string(R.string.cancel))
                ?.setDialogListener({
                    resultLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                })
                ?.show()
        }
        return isLocationEnabled
    }

    /**
     * flag -> true表示定位成功，当不一定有定位对象，false表示定位失败，一定不会有定位对象
     */
    fun setOnLocationListener(listener: OnLocationListener) {
        this.listener = listener
    }

    /**
     * 生命周期管理
     */
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_PAUSE -> stop()
            Lifecycle.Event.ON_DESTROY -> {
                destroy()
                listener = null
                resultLauncher.unregister()
                source.lifecycle.removeObserver(this)
            }
            else -> {}
        }
    }

    /**
     * 回调监听
     */
    interface OnLocationListener {
        /**
         * 定位详细信息，是否成功
         */
        fun onLocationChanged(aMapLocation: AMapLocation?, flag: Boolean)

        /**
         * gps开启信息，是否开启
         */
        fun onGpsSetting(flag: Boolean)
    }

}