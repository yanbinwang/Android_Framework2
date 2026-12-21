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
    private var locateTimeoutJob: Job? = null
    private var listener: OnLocationListener? = null
    private var locationClient: AMapLocationClient? = null
    private val resultLauncher = registrar.registerResult {
        listener?.onGpsSetting(it.resultCode == Activity.RESULT_OK)
    }
    private val locationManager by lazy { activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager }
    private val dialog by lazy { AppDialog(activity) }

    companion object {
        // 经纬度Json -> 默认杭州
        private const val AMAP_JSON = "{latitude:30.2780010000,longitude:120.1680690000}"
        private const val AMAP_LATLNG = "amap_latlng"
        internal val aMapLatLng = DataStringCache(AMAP_LATLNG, AMAP_JSON)
        // 定位超时时间，单位ms，和高德httpTimeOut对齐
        private const val AMAP_RETRY_DELAY = 8000L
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
            /**
             * 设置定位场景
             *  1) SignIn（签到）
             *  单次定位、收敛、择优，愿意多等一小段时间（1~3s），筛选一个稳定性最好、跳变少的点位返回；拿到满意结果就结束本轮定位，不追求飞快回调，优先保证这一个点不漂移、不跳点，只需要一个坐标提交，不需要持续轨迹
             *  2) Transport（出行）
             *  连续定位，车 / 导航场景；GPS 一旦连上之后，优先持续 GPS 点，暂时屏蔽网络定位；GPS 丢星一段时间后，才降级切回网络定位，如果 GPS 弱、城市峡谷，长时间卡在差的 GPS 点，不会频繁切 WiFi / 基站修正。单点精度不一定差，但单点很容易漂移，不适合 “拍一张照、打一次卡” 这种单次快照
             *  3) Sport（运动）
             *  和 Transport 逻辑几乎一套：连续定位、轨迹优先、户内外平滑切换；适合跑步骑行，高频持续打点。同样，优化目标是轨迹连贯，不是单次快照稳定
             */
            locationPurpose = AMapLocationClientOption.AMapLocationPurpose.SignIn
            // 设置定位间隔,单位毫秒，默认 2000ms
            // 当前isOnceLocationLatest=true，单次定位模式下该参数不生效，仅保留备查
            interval = 1000
            // 请求超时时间，单位是毫秒，默认 30000ms，建议超时时间不要低于 8000ms
            httpTimeOut = AMAP_RETRY_DELAY
            // 设置是否 GPS 优先 (只在高精度模式下有效)
            isGpsFirst = true
//            // true 表示允许外界在定位 SDK 通过 GPS 定位时模拟位置，false 表示不允许模拟 GPS 位置(签到打卡场景，这个开关打开是允许模拟位置注入，风控上很容易出问题)
//            isMockEnable = true
            // 设置是否返回方向角(取值范围：【0，360】，其中0度表示正北方向，90度表示正东，180度表示正南，270度表示正西)
            isSensorEnable = true
            // 开启地址解析
            isNeedAddress = true
            // 启动定位时 SDK 会返回最近 3s 内精度最高的一次定位结果（+）如果设置其为true，setOnceLocation(boolean b)接口也会被设置为true，反之不会，默认为false
            isOnceLocationLatest = true
        }
        // 设置定位参数
        locationClient?.setLocationOption(aMapLocationClientOption)
//        // 启动后台定位，第一个参数为通知栏 ID，建议整个 APP 使用一个
//        locationClient?.enableBackgroundLocation(NOTIFY_ID_LOCATION, activity.builder(title = APPLICATION_NAME, text = string(R.string.mapLocationLoading)).build())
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
        stopLocation()
    }

    /**
     * 开始定位 (高德的 isStart 取到的不是实时的值,直接调取开始或停止内部 api 会做判断)
     * 1) 必须具备定位权限，不区分安卓版本！用于打卡，签到，地图矫正
     * 2) 高德定位属于前台服务 (startForeground) 安卓官方规定启动前台服务必须绑定 Notification 但区分一点，绑定后 Notification 是否弹出和服务正常运行是两概念，
     *   服务只管是否绑定了 Notification 但 Notification 是否弹出则是和高版本 (安卓13+) 是否开启推送通知权限有关 ("android.permission.POST_NOTIFICATIONS")
     * @param isToast 是否在重复发起定位时弹出“正在定位”提示
     */
    fun startLocation(isToast: Boolean = true) {
        if (isLocating) {
            if (isToast) R.string.mapLocationProcessing.toast()
            return
        }
        isLocating = true
        locateTimeoutJob?.cancel()
        locateTimeoutJob = activity.schedule({
            stopLocation()
            listener?.onLocationChanged(null, false)
        }, AMAP_RETRY_DELAY)
        try {
            // 每次启动定位前重新开启后台定位通知
            locationClient?.enableBackgroundLocation(NOTIFY_ID_LOCATION, activity.builder(title = APPLICATION_NAME, text = string(R.string.mapLocationLoading)).build())
            locationClient?.startLocation()
        } catch (e: Exception) {
            e.printStackTrace()
            stopLocation()
            listener?.onLocationChanged(null, false)
        }
    }

    /**
     * 停止定位，在页面 OnDestroy 调用
     */
    fun stopLocation() {
        // 关闭后台定位，参数为 true 时会移除通知栏，为 false 时不会移除通知栏，但是可以手动移除
        locationClient?.disableBackgroundLocation(true)
        // 结束定位(高德的 isStart 取到的不是实时的值,直接调取开始或停止内部 api 会做判断)
        locationClient?.stopLocation()
        // 清空消息
        isLocating = false
        // 清空事务
        locateTimeoutJob?.cancel()
    }

    /**
     * 释放定位SDK资源，销毁定位客户端
     * 调用后当前 Helper 实例不再允许继续定位，页面销毁时调用
     */
    fun release() {
        stopLocation()
        locationClient?.unRegisterLocationListener(this)
        locationClient?.onDestroy()
        locationClient = null
    }

    /**
     * 检查GPS状态，未开启则弹出弹窗引导跳转定位设置页
     * @param block GPS 当前已经开启时，同步执行的回调（不会在用户从设置页返回后执行）
     */
    fun checkGps(block: () -> Unit = {}) {
        // 判断GPS模块是否开启，如果没有则开启
        val isLocationEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager?.isLocationEnabled
        } else {
            locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.orFalse
        if (!isLocationEnabled) {
            dialog
                .setParams(string(R.string.hint), string(R.string.mapGps), string(R.string.mapGpsGoSetting), string(R.string.cancel))
                .setDialogListener({
                    resultLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                })
                .show()
        } else {
            block.invoke()
        }
    }

    /**
     * 清空本地缓存的高德经纬度
     * 推荐在打卡页面【准备开始定位前】调用，避免跨城市移动后定位失败返回旧城市点位
     */
    fun clearLocationCache() {
        aMapLatLng.del()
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
            Lifecycle.Event.ON_PAUSE -> {
                stopLocation()
            }
            Lifecycle.Event.ON_DESTROY -> {
                release()
                listener = null
                dialog.dismiss()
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
        fun onLocationChanged(location: AMapLocation?, flag: Boolean)

        /**
         * gps开启信息，是否开启
         */
        fun onGpsSetting(flag: Boolean)
    }

}