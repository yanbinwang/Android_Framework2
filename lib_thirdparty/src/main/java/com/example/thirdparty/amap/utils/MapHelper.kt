package com.example.thirdparty.amap.utils

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.amap.api.location.AMapLocation
import com.amap.api.maps.AMap
import com.amap.api.maps.AMapOptions
import com.amap.api.maps.MapView
import com.amap.api.maps.model.LatLng
import com.example.amap.utils.moveToLatLng
import com.example.amap.utils.setZoomLevel
import com.example.common.utils.function.ActivityResultRegistrar
import com.example.common.utils.permission.checkSelfLocation
import com.example.common.utils.toObj
import com.example.framework.utils.function.value.orZero
import com.example.thirdparty.amap.utils.LocationHelper.Companion.aMapLatLng

/**
 *  Created by wangyanbin
 *  高德地图工具类 (https://lbs.amap.com/api/android-sdk/guide/computing-equipment/coordinate-transformation)
 *  override fun onSaveInstanceState(outState: Bundle) {
 *     super.onSaveInstanceState(outState)
 *     helper.saveInstanceState(outState)
 * }
 *
 * override fun initView(savedInstanceState: Bundle?) {
 *     super.initView(savedInstanceState)
 *     // 绑定地图，让地图移动到传入的经纬度点
 *     helper.bind(savedInstanceState, mBinding?.aMap)
 *     helper.moveCamera(LatLng(bean?.latitude.orZero, bean?.longitude.orZero))
 *     // 禁止滑动
 *     helper.aMap?.uiSettings?.isScrollGesturesEnabled = false
 * }
 *
 *  isScrollGesturesEnabled：拖动平移地图，默认 true。如果你的页面地图不允许拖动，就设 false；需要拖动就保留默认
 *  isZoomGesturesEnabled：双指捏合缩放地图手势，默认 true。只是关掉缩放按钮（isZoomControlsEnabled）不会禁用捏合缩放，这点很容易搞混
 *  isMyLocationButtonEnabled：定位小按钮，默认 true，不需要就 false
 *  isScaleControlsEnabled：比例尺控件，默认 false，需要才打开
 *  isIndoorSwitchEnabled：室内楼层切换控件，不需要就 false
 *  setAllGesturesEnabled(false)：一键全部手势关闭（平移、缩放、旋转、倾斜一起关），适合纯静态展示地图场景
 *
 *  setAllGesturesEnabled(false) 一次性关掉 4 种手势：
 *  1) scroll 拖动平移
 *  2) zoom 双指捏合缩放
 *  3) rotate 旋转
 *  4) title 俯仰倾斜
 */
class MapHelper(private val activity: FragmentActivity, registrar: ActivityResultRegistrar) : LifecycleEventObserver {
    private var mapView: MapView? = null
    private val mapLatLng by lazy { aMapLatLng.get().toObj(LatLng::class.java) ?: LatLng(0.0, 0.0) } // 默认地图经纬度-杭州
    private val location by lazy { LocationHelper(activity, registrar) }
    /**
     * 地址控件
     */
    var aMap: AMap? = null
        private set
    /**
     * 详细定位类
     */
    var aMapLocation: AMapLocation? = null
        private set
    /**
     * 經緯度
     */
    val latLng get() = LatLng(aMapLocation?.latitude.orZero, aMapLocation?.longitude.orZero)
    /**
     * 是否定位成功
     */
    val isSuccessful get() = aMapLocation != null

    /**
     * 绑定页面生命周期
     */
    init {
        activity.lifecycle.addObserver(this)
    }

    /**
     * 绑定地图
     */
    fun bind(savedInstanceState: Bundle?, mapView: MapView?, initLoaded: Boolean = true) {
        this.mapView = mapView
        this.aMap = mapView?.map
        // 在 Activity 执行 onCreate 时执行 mMapView.onCreate(savedInstanceState) 创建地图
        mapView?.onCreate(savedInstanceState)
        // 更改地图 logo 设置 (映射隐藏容易被高德轮询查到, 从而封禁key)
//        mapView?.viewTreeObserver?.addOnGlobalLayoutListener {
//            try {
//                // 地图框架
//                val child = mapView.getChildAt(0) as? ViewGroup
//                val logo = child?.getChildAt(2)
//                // 隐藏logo
//                logo?.gone()
//                // 映射内部方法
//                val uiSettings = aMap?.uiSettings
//                val method = uiSettings?.javaClass?.getDeclaredMethod("setLogoEnable", Boolean::class.javaPrimitiveType)
//                method?.isAccessible = true
//                method?.invoke(uiSettings, false)
//            } catch (e: Exception) {
//                e.printStackTrace()
//            }
//        }
        val uiSettings = aMap?.uiSettings
        uiSettings?.logoPosition = AMapOptions.LOGO_POSITION_BOTTOM_RIGHT
        uiSettings?.logoSizeScale = 0.15f
        uiSettings?.setLogoBottomMargin(2)
//        uiSettings?.setLogoLeftMargin(2)
        // 第二个参数是比例 0~1f，0=贴最右，0.05f 就是离右边有一点距离
        uiSettings?.setLogoMarginRate(AMapOptions.LOGO_MARGIN_RIGHT, 0.05f)
        // 禁止旋转手势
        uiSettings?.isRotateGesturesEnabled = false
        // 关闭右上角缩放 +/- 按钮（只是控件，不影响缩放手势）
        uiSettings?.isZoomControlsEnabled = false
        // 禁止俯仰/3D倾斜手势（双指上下滑）
        uiSettings?.isTiltGesturesEnabled = false
        // 显示实时交通状况
        aMap?.isTrafficEnabled = true
        // 调整缩放级别
        aMap?.setZoomLevel(18f)
        // 地图加载完成，定位一次，让地图移动到坐标点
        aMap?.setOnMapLoadedListener {
            // 是否需要在网络发生改变时，移动地图
            if (initLoaded) {
                // 先移动到默认点再检测权限定位
                aMap.moveToLatLng(mapLatLng)
                startLocation()
            }
        }
        // 初始化定位回调
        location.setOnLocationListener(object : LocationHelper.OnLocationListener {
            override fun onLocationChanged(location: AMapLocation?, flag: Boolean) {
                aMapLocation = location
                if (flag) {
                    aMap.moveToLatLng(latLng)
                } else {
                    aMap.moveToLatLng(mapLatLng)
                }
            }

            override fun onGpsSetting(flag: Boolean) {
            }
        })
    }

    /**
     * 存储-保存地图当前的状态（对应页面调取）
     */
    fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
    }

    /**
     * 地图定位
     */
    fun startLocation() {
        if (activity.checkSelfLocation()) {
            location.startLocation()
        }
    }

    /**
     * 生命周期管控
     */
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> {
                mapView?.onResume()
            }
            Lifecycle.Event.ON_PAUSE -> {
                mapView?.onPause()
            }
            Lifecycle.Event.ON_DESTROY -> {
                mapView?.onDestroy()
                aMapLocation = null
                aMap = null
                mapView = null
                source.lifecycle.removeObserver(this)
            }
            else -> {}
        }
    }

}