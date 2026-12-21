package com.example.mvvm

import android.content.Context
import android.os.Build
import com.amap.api.services.core.ServiceSettings
import com.amap.apis.utils.core.api.AMapUtilCoreApi
import com.example.common.BaseApplication
import com.example.common.utils.builder.buildCrashContent
import com.example.common.utils.builder.writeCrashReport
import com.example.framework.utils.function.value.isDebug
import com.example.gallery.utils.GlideLoader
import com.example.mvvm.activity.MainActivity
import com.example.objectbox.dao.MyObjectBox
import com.example.thirdparty.media.provider.oss.OssDBHelper
import com.example.thirdparty.media.provider.oss.OssFactory
import com.example.thirdparty.utils.NotificationUtil
import com.example.thirdparty.wechat.WXManager
import com.example.gallery.feature.album.Album
import com.example.gallery.feature.album.bean.AlbumConfig
import io.objectbox.BoxStore
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Created by WangYanBin on 2020/8/14.
 * 1) 如果三方库不依赖于 common 库，则需要在 Application 中初始化的方法统一放在 BaseApplication 中
 * 2) 如果依赖了 common 库，且在 thirdparty 中做了二次工具类的封装，此时若还需在 Application 中初始化，放在 MyApplication 中
 */
class MyApplication : BaseApplication() {
    // 数据库
    private lateinit var boxStore: BoxStore

    companion object {
        val instance: MyApplication
            get() = BaseApplication.instance as MyApplication
        // my中的三方库是否完成加载
        var isLoaded = AtomicBoolean(false)
    }

    override fun onCreate() {
        super.onCreate()
        initialize()
    }

    // 初始化一些第三方控件和单例工具类等
    private fun initialize() {
        if (isDebug) {
            initDebugging()
        } else {
            initCrashHandler()
        }
        // 通知栏初始化
        initNotification()
        // 初始化图片库类
        initAlbum()
        // 数据库初始化
        initDao()
        // 初始化oss
        initOss()
        // 初始化进程监听
        setOnStateChangedListener {
            if (it) {
                initOss()
            }
        }
        // 授权初始化
        setOnPrivacyAgreedListener {
            if (it && !isLoaded.get()) {
                isLoaded.set(true)
                initAMap()
            }
        }
        // 初始化需要授权的库 -> 重写是为了触发 setOnPrivacyAgreedListener，传 false 的话 BaseApplication 内的就不会再初始化一次了
        initPrivacyAgreed(false)
    }

    /**
     * 1) getMethod(String name, Class<?>... parameterTypes)
     * 作用：获取当前类或其父类中所有 public 方法，包括继承的方法。
     * 若方法存在但非 public，会抛出 NoSuchMethodException。
     * 只能获取 public 方法，无法获取 private/protected 方法。
     * 2) getDeclaredMethod(String name, Class<?>... parameterTypes)
     * 作用：获取当前类中所有声明的方法（无论访问修饰符），但不包括父类的方法。
     * 虽然能获取私有方法，但调用前需通过 method.setAccessible(true) 突破访问限制。
     * 无法获取父类的方法（即使父类方法是 public）。
     */
    private fun initDebugging() {
        try {
            // 加载 DebuggingUtil 类
            val debuggingUtilClass = Class.forName("com.example.debugging.utils.DebuggingUtil")
            // 获取 init 方法（参数：Context, Class<?>）
            val initMethod = debuggingUtilClass.getMethod("init", Context::class.java, Class::class.java)
//            // 解除访问限制（如果是private）
//            initMethod.isAccessible = true
            // 调用静态方法
            initMethod.invoke(null, applicationContext, MainActivity::class.java)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 三方库（如 Firebase Crashlytics、Bugly、Sentry）的 Handler 就会被 killProcess 截断，导致它们完全收不到崩溃
     */
    private fun initCrashHandler() {
        // 设置全局异常处理器
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // 捕获异常并生成日志
            val crashLog = buildCrashContent(throwable, thread.let { it.name to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) it.threadId() else it.id) })
            // 保存日志到本地文件
            writeCrashReport(crashLog)
            // 正常退出，不强行重启
            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(0)
        }
    }

    private fun initNotification() {
        NotificationUtil.init(applicationContext)
    }

    private fun initAlbum() {
        Album.initialize(AlbumConfig.newBuilder()
            .setAlbumLoader(GlideLoader()) // 设置Album加载器。
            .build())
    }

    private fun initDao() {
        // 确保只初始化一次（Kotlin内部处理线程安全）
        if (!::boxStore.isInitialized) {
            boxStore = MyObjectBox.builder()
                .androidContext(applicationContext)
                .build()
        }
    }

    private fun initOss() {
        OssDBHelper.init(boxStore)
        OssFactory.instance.initialize()
    }

    private fun initAMap() {
        // 高德地图隐私政策合规
        ServiceSettings.updatePrivacyShow(applicationContext, true, true)
        ServiceSettings.updatePrivacyAgree(applicationContext, true)
        // 基础库设置是否允许采集个人及设备信息
        AMapUtilCoreApi.setCollectInfoEnable(true)
    }

    /**
     * 程序被销毁时会调用，真机不会调取
     */
    override fun onTerminate() {
        super.onTerminate()
        isLoaded.set(false)
        boxStore.close()
        WXManager.instance.unRegToWx()
    }

}