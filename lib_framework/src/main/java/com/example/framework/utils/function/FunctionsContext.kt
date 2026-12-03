package com.example.framework.utils.function

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.PendingIntent
import android.app.RemoteAction
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcelable
import android.provider.Settings
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.AnimRes
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.annotation.LayoutRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.databinding.ViewDataBinding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleService
import com.example.framework.utils.function.value.orFalse
import com.example.framework.utils.function.value.toNewList
import com.example.framework.utils.function.value.writeBundle
import java.io.Serializable
import java.util.concurrent.ConcurrentHashMap


//------------------------------------context扩展函数类------------------------------------
/**
 * 获取 resources 中的 color
 */
fun Context.color(@ColorRes res: Int): Int {
    return ContextCompat.getColor(this, res)
}

/**
 * 获取 resources 中的 drawable
 * 1) 如果只是设置图片展示 (只读取不修改)，不改 alpha/tint/colorFilter 等状态则不需要 mutate()
 * 2) 只要在代码中动态修改一个 Drawable 的状态（alpha、tint、colorFilter 等），就必须先调用 mutate() 并使用其返回值，否则会污染全局共享缓存，导致难以排查的 UI Bug
 */
fun Context.drawable(@DrawableRes res: Int, isMutate: Boolean = true): Drawable? {
    return ContextCompat.getDrawable(this, res)?.let { origin ->
        if (isMutate) origin.mutate() else origin
    }
}

/**
 * 獲取 Typeface 字體(res下新建一个font文件夹)
 * ResourcesCompat.getFont(this, R.font.font_semi_bold)
 */
fun Context.font(@FontRes res: Int): Typeface? {
    return ResourcesCompat.getFont(this, res)
}

/**
 * 获取Resources中的Dimes
 */
fun Context.dimen(@DimenRes res: Int): Float {
    return try {
        resources.getDimension(res)
    } catch (e: Exception) {
        e.printStackTrace()
        0f
    }
}

/**
 * 获取Resources中的String
 */
fun Context.string(@StringRes res: Int, vararg param: Int): String {
    val args = param.toNewList { string(it) }.toTypedArray()
    return String.format(string(res), args)
}

fun Context.string(@StringRes res: Int, vararg param: String): String {
    return String.format(string(res), *param)
}

fun Context.string(@StringRes res: Int): String {
    return try {
        resources.getString(res)
    } catch (e: Exception) {
        e.printStackTrace()
        ""
    }
}

/**
 * 获取资源文件id
 */
@SuppressLint("ResourceType")
fun Context.defTypeId(name: String, defType: String): Int {
    return try {
        resources.getIdentifier(name, defType, packageName)
    } catch (e: Exception) {
        e.printStackTrace()
        0
    }
}

/**
 * 通过字符串获取drawable下的xml文件
 */
fun Context.defTypeDrawable(name: String, isMutate: Boolean = true): Drawable? {
    return drawable(defTypeId(name, "drawable"), isMutate)
}

/**
 * 通过字符串获取mipmap下的图片文件
 */
fun Context.defTypeMipmap(name: String, isMutate: Boolean = true): Drawable? {
    return drawable(defTypeId(name, "mipmap"), isMutate)
}

/**
 * 获取drawable下指定类型的xml文件 (LayerDrawable,BitmapDrawable,ColorDrawable,VectorDrawable等)
 */
inline fun <reified T : Drawable> Context?.getTypedDrawable(@DrawableRes res: Int): T? {
    this ?: return null
    val drawable = ResourcesCompat.getDrawable(resources, res, theme)
    return drawable as? T
}

/**
 * 生成 View
 * @param res 布局资源 id
 * @param root 父容器，用于解析 xml 根节点的 LayoutParams
 * @param attachToRoot 加载出来的布局，要不要立刻添加到 root（父容器）中，默认等于 root != null
 *
 * 1) attachToRoot = true
 *    把布局添加到 root 里面
 *    返回值：root 本身
 *    使用场景：立刻把布局加到父布局里
 * 2) attachToRoot = false
 *    不添加到 root 里，但会用 root 来计算正确的布局参数（LayoutParams）
 *    返回值：加载的布局本身
 *    使用场景：比如 RecyclerView 的 item、ViewPager 的页面、Fragment#onCreateView
 *            这类框架内部会自行 addView，如果不传 false，会抛异常：child already has a parent
 */
fun Context.inflate(@LayoutRes res: Int, root: ViewGroup? = null, attachToRoot: Boolean = root != null): View {
    return LayoutInflater.from(this).inflate(res, root, attachToRoot)
}

/**
 * 快速创建 RemoteAction
 * @param iconRes 图标资源 ID
 * @param title 按钮标题（用于无障碍服务和长按提示）
 * @param contentDescription 内容描述（用于屏幕阅读器）
 * @param pendingIntent 点击触发的 PendingIntent
 */
@RequiresApi(Build.VERSION_CODES.O)
fun Context.remoteAction(@DrawableRes iconRes: Int, title: CharSequence, contentDescription: CharSequence = title, pendingIntent: PendingIntent): RemoteAction {
    return RemoteAction(Icon.createWithResource(this, iconRes), title, contentDescription, pendingIntent)
}

/**
 * 粘贴板操作
 */
fun Context.setPrimaryClip(label: String, text: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText(label, text))
}

fun Context.getPrimaryClip(): String {
    val clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    // 判断剪切版时候有内容
    if (!clipboardManager?.hasPrimaryClip().orFalse) return ""
    // 获取 text
    return clipboardManager?.primaryClip?.getItemAt(0)?.text.toString()
}

/**
 * 安全获取 MetaData Bundle 返回 null 表示未配置或读取失败
 */
fun Context.getMetaData(): Bundle? {
    return try {
        packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA).metaData
    } catch (e: PackageManager.NameNotFoundException) {
        e.printStackTrace()
        null
    }
}

/**
 *  获取android当前可用运行内存大小(byte)
 */
fun Context.getAvailMemory(): Long {
    val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memoryInfo = ActivityManager.MemoryInfo()
    activityManager?.getMemoryInfo(memoryInfo)
    return memoryInfo.availMem
}

/**
 * 获取当前应用使用的内存大小(byte)
 */
fun Context.getSampleMemory(): Long {
    return try {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = activityManager?.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid()))
        if (memInfo.isNullOrEmpty()) return 0L
        val pssKb = memInfo[0].totalPss
        // 异常设备可能返回负数 PSS，防御性取 0
        if (pssKb <= 0) return 0L
        // PSS 单位是 KB，转 Byte；用 Long 防溢出
        pssKb.toLong() * 1024L
    } catch (_: Exception) {
        0L
    }
}

/**
 * 判断手机是否开启开发者模式
 */
fun Context.isAdbEnabled(): Boolean {
    return Settings.Secure.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) > 0
}

/**
 * 是否安装了XXX应用
 */
fun Context.isAvailable(packageName: String): Boolean {
    return run {
        try {
            packageManager.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }.orFalse
}

/**
 * 启动前台服务的统一入口
 * Service 内部必须在 onCreate/onStartCommand 中 5s 内调用 startForeground()，否则系统会抛出 RemoteServiceException 并杀死进程
 * - Android O+：自动使用 startForegroundService()，兼容前/后台调用
 * - Android O-：回退到 startService()
 */
fun Context.startServiceCompat(cls: Class<out Service>, vararg pairs: Pair<String, Any?>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // Android O+ 在【后台】启动前台服务时，必须使用此 API，如果调用方确定处于前台，仍可使用普通 startService()，此处统一 startForegroundService()
        startForegroundService(getIntent(cls, *pairs))
    } else {
        startService(getIntent(cls, *pairs))
    }
}

/**
 * 停止服务
 * 1) stopSelf() — 服务自己停自己
 * 2) stopService(Intent) — 外部组件停服务
 */
fun Context.stopServiceCompat(cls: Class<out Service>): Boolean {
    return stopService(getIntent(cls))
}

/**
 * 绑定服务的扩展函数（带自动解绑保护）
 * @param cls 服务类
 * @param flags 绑定标志，默认 BIND_AUTO_CREATE
 *  日常必用:
 *    BIND_AUTO_CREATE: 服务不存在时自动创建 -> 默认选项，你的扩展函数默认值设这个就对了
 *    BIND_ADJUST_WITH_ACTIVITY: 绑定期间提升服务优先级，防止被系统杀掉 -> 前台 UI 强依赖的服务（如音乐播放、实时定位）
 *  偶尔用到:
 *    BIND_NOT_FOREGROUND: 不让绑定的服务获得前台优先级 -> 后台同步、数据预加载等不重要的服务
 *    BIND_ABOVE_CLIENT: 服务优先级高于客户端 -> 客户端是后台任务，但服务需要更高存活率
 *    BIND_ALLOW_OOM_MANAGEMENT: 允许系统在内存紧张时杀掉该服务 -> 可恢复的非关键服务（如缓存预热）
 *  几乎不用:
 *    BIND_WAIVE_PRIORITY: 绑定不影响服务优先级（极少用）
 *    BIND_IMPORTANT: 将服务视为重要进程（API 23+，已被 ADJUST_WITH_ACTIVITY 替代）
 *    BIND_EXTERNAL_SERVICE: 绑定外部应用的服务（跨应用 IPC 专用）
 *    BIND_INCLUDE_CAPABILITIES: 传递客户端权限给服务（安全敏感场景）
 * @param lifecycleOwner 传入后自动在 onDestroy 时解绑，防止泄漏；不传则需手动解绑
 * @param onConnected 连接成功回调，返回 IBinder
 * @param onDisconnected 异常断开回调（正常 unbind 不会触发）
 * @return ServiceConnection 对象，可用于手动 unbind
 */
fun Context.bindServiceCompat(cls: Class<out Service>, flags: Int = Context.BIND_AUTO_CREATE, lifecycleOwner: LifecycleOwner? = null, onConnected: (IBinder) -> Unit = {}, onDisconnected: () -> Unit = {}): ServiceConnection {
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            onConnected(binder)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // 仅在异常断开时调用（如服务进程崩溃），正常 unbind 不会触发
            onDisconnected()
        }
    }
    val bound = bindService(Intent(this, cls), connection, flags)
    if (!bound) {
        throw IllegalStateException("bindService 失败！请检查 ${cls.simpleName} 是否已在 AndroidManifest.xml 中声明")
    }
    lifecycleOwner.doOnDestroy {
        unbindServiceCompat(connection)
    }
    return connection
}

/**
 * 安全解绑服务，忽略未绑定/已解绑的异常
 */
fun Context.unbindServiceCompat(connection: ServiceConnection) {
    try {
        unbindService(connection)
    } catch (_: IllegalArgumentException) {
        // 已经解绑或未成功绑定，忽略
    }
}

/**
 * 检测服务是否正在运行
 * ConcurrentHashMap 的 key 是强引用,在 Application 里需要清空
 * WeakHashMap 的 key 是弱引用。当 Class 对象没有被强引用持有时，GC 回收后对应的 entry 会被自动清除。这意味着：
 * 1) 服务明明还在运行，但 isServiceRunning() 返回 false
 * 2) 行为不可预测，取决于 GC 时机
 */
val serviceStateMap by lazy { ConcurrentHashMap<Class<*>, Boolean>() } // 服务状态跟踪器

fun Context.isServiceRunning(serviceClass: Class<*>): Boolean {
    // 检查自维护的服务状态
    val isServiceMarkedRunning = serviceStateMap[serviceClass] ?: false
    // 获取页面管理器用于查询进程信息
    val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
//    // 检查应用进程是否存活（避免进程被杀后状态未更新）
//    val isProcessAlive = activityManager?.runningAppProcesses?.any { processInfo ->
//        processInfo.uid == applicationInfo.uid &&
//                processInfo.processName == packageName &&
//                processInfo.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
//    } ?: false
    /**
     *  检查应用主进程是否存活作为兜底校验：防止进程被系统强杀后 onDestroy 未执行导致 map 中残留脏数据
     *  不限制 importance 级别，因为后台服务的进程重要性可能低于 IMPORTANCE_VISIBLE
     */
    val isProcessAlive = activityManager?.runningAppProcesses?.any {
        it.uid == applicationInfo.uid && it.processName == packageName
    } ?: false
    // 进程已死亡但 map 中仍有残留状态 → 主动清理，避免后续误判
    if (!isProcessAlive) {
        serviceStateMap.remove(serviceClass)
    }
    // 双重确认：自维护状态为 true 且进程确实存活，才判定服务正在运行
    return isServiceMarkedRunning && isProcessAlive
}

/**
 * 扩展 LifecycleService 自动管理状态,让服务继承 TrackableLifecycleService
 */
abstract class TrackableLifecycleService : LifecycleService() {
    override fun onCreate() {
        super.onCreate()
        serviceStateMap[this::class.java] = true
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceStateMap.remove(this::class.java)
    }
}

/**
 * 辅助服务是否开启
 * // 检查权限是否开启
 * if (!isAccessibilityServiceEnabled(MyAccessibilityService::class.java)) {
 *     // 跳转到无障碍设置页面(pullUpAccessibility())
 *     val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
 *     startActivity(intent)
 * }
 */
fun Context?.isAccessibilityServiceEnabled(service: Class<*>): Boolean {
    this ?: return false
    val enabledServices = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabledServices)
    while (splitter.hasNext()) {
        val componentName = splitter.next()
        val serviceComponent = ComponentName(this, service)
        if (componentName == serviceComponent.flattenToString()) {
            return true
        }
    }
    return false
}

/**
 * 跳转到指定 Class 类页面，支持以键值对形式透传参数
 * 1) 若调用者是 Application（如从推送、后台服务拉起），自动补 FLAG_ACTIVITY_NEW_TASK，否则系统会抛异常
 * 3) 参数统一写入 Bundle，由 [Bundle.writeBundle] 统一处理类型分发
 */
fun Context.startActivity(cls: Class<out Activity>, vararg pairs: Pair<String, Any?>) {
    startActivity(getIntent(cls, *pairs).apply {
        // Application 上下文没有任务栈，必须指定 NEW_TASK
        if (this@startActivity is Application) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    })
}

/**
 * 以 startActivityForResult 方式跳转，支持透传参数
 * @param cls 目标 Activity
 * @param requestCode 请求码，用于 onActivityResult 回调区分来源
 * @param pairs 键值对参数
 */
fun Activity.startActivityForResult(cls: Class<out Activity>, requestCode: Int, vararg pairs: Pair<String, Any?>) {
    startActivityForResult(getIntent(cls, *pairs), requestCode)
}

/**
 * 构建指向目标 Class 的 Intent，并附带键值对参数，内部会先把所有参数写入一个 [Bundle]，再通过 [Intent.putExtras] 整体塞入，避免逐个 put 时类型判断散落各处。
 * @param cls 目标 Context（通常是 Activity 类）
 * @param pairs 键值对参数，value 必须是 [Bundle.writeBundle] 支持的类型
 */
fun Context.getIntent(cls: Class<out Context>, vararg pairs: Pair<String, Any?>): Intent {
    val intent = Intent(this, cls)
    val bundle = Bundle()
    bundle.writeBundle(*pairs)
    intent.putExtras(bundle)
    return intent
}

/**
 * 设置当前 Activity 的返回结果，并附带键值对参数
 * @param resultCode 结果码（RESULT_OK / RESULT_CANCELED / 自定义码）
 * @param pairs 回传给上一个页面的键值对参数
 * @return 返回 this，支持链式调用后直接 finish()
 */
fun Activity.withResult(resultCode: Int, vararg pairs: Pair<String, Any?>): Activity {
    val intent = Intent()
    val bundle = Bundle()
    bundle.writeBundle(*pairs)
    intent.putExtras(bundle)
    setResult(resultCode, intent)
    return this
}

/**
 * 为 Fragment 设置 arguments 参数 (替代无参构造 + setArguments，避免 Fragment 重建时参数丢失)
 */
fun Fragment.withArguments(vararg pairs: Pair<String, Any?>): Fragment {
    val bundle = Bundle()
    bundle.writeBundle(*pairs)
    arguments = bundle
    return this
}

/**
 * 旧版单次转场动画，底层包装 overridePendingTransition
 * 场景区分：
 * 1) 外部 App 唤起当前 Activity：可在 onCreate 内调用，动画生效
 * 2) 同 App 内部 startActivity 跳转：推荐在 startActivity() 紧跟后面调用；写在 onCreate 存在 ROM 兼容性风险，部分机型失效
 * 3) 关闭页面：必须紧跟 finish() 之后调用
 */
fun Activity?.overrideTransition(@AnimRes enterAnim: Int, @AnimRes exitAnim: Int, @ColorInt backgroundColor: Int = Color.TRANSPARENT) {
    this ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        overridePendingTransition(enterAnim, exitAnim, backgroundColor)
    } else {
        overridePendingTransition(enterAnim, exitAnim)
    }
}

/**
 * 一行配置 Activity 转场动画 (API 34+ 针对页面的配置可以使用该扩展)
 * @param openPair 打开时的 (进入动画, 退出动画)
 * @param closePair 关闭时的 (进入动画, 退出动画)
 * @param backgroundPair (打开时背景色, 关闭时背景色)
 */
fun Activity?.overrideTransition(openPair: Pair<Int, Int>, closePair: Pair<Int, Int>, backgroundPair: Pair<Int, Int> = Pair(Color.TRANSPARENT, Color.TRANSPARENT)) {
    this ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val (openEnter, openExit) = openPair
        val (closeEnter, closeExit) = closePair
        val (openBackground, closeBackground) = backgroundPair
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, openEnter, openExit, openBackground)
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, closeEnter, closeExit, closeBackground)
    }
}

/**
 * 安全设置屏幕方向，自动规避 API 26 透明/浮动 Activity 的 IllegalStateException
 * 关键: 透明主题页面一律不得在 AndroidManifest 里指定 screenOrientation)
 * @param orientation 屏幕方向常量，取值参考 [ActivityInfo.SCREEN_ORIENTATION_PORTRAIT]、[ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE]、[ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED] 等
 */
fun Activity?.safeSetRequestedOrientation(orientation: Int) {
    this ?: return
    val safeOrientation = if (Build.VERSION.SDK_INT == Build.VERSION_CODES.O) {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    } else {
        orientation
    }
    requestedOrientation = safeOrientation
}

/**
 * 判断当前页面是否有传递参数
 */
fun Activity.hasExtras(): Boolean {
    return intent.extras != null
}

fun Fragment.hasArguments(): Boolean {
    return arguments != null
}

/**
 * 页面间取值扩展
 * 1) Intent 本身不为空，但 intent.extras 可能为 null, 没有传递参数时，extras 就是 null
 * 2) inline：编译期把函数代码直接粘贴到调用处，省掉函数调用开销。
 *    reified：靠 inline 帮忙，保留泛型真实类型，运行时不擦除。
 */
fun Activity.intentString(key: String, default: String = ""): String {
    return intent.getStringExtra(key) ?: default
}

fun Activity.intentInt(key: String, default: Int = 0): Int {
    return intent.getIntExtra(key, default)
}

fun Activity.intentLong(key: String, default: Long = 0L): Long {
    return intent.getLongExtra(key, default)
}

fun Activity.intentFloat(key: String, default: Float = 0f): Float {
    return intent.getFloatExtra(key, default)
}

fun Activity.intentDouble(key: String, default: Double = 0.0): Double {
    return intent.getDoubleExtra(key, default)
}

fun Activity.intentBoolean(key: String, default: Boolean = false): Boolean {
    return intent.getBooleanExtra(key, default)
}

fun Activity.intentStringArrayList(key: String, default: ArrayList<String> = arrayListOf()): ArrayList<String> {
    return intent.getStringArrayListExtra(key) ?: default
}

inline fun <reified T : Serializable> Activity.intentSerializable(key: String): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getSerializableExtra(key, T::class.java)
    } else {
        intent.getSerializableExtra(key) as? T
    }
}

inline fun <reified T : Serializable> Activity.intentSerializableArrayList(name: String): ArrayList<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getSerializableExtra(name, ArrayList::class.java)
    } else {
        intent.getSerializableExtra(name)
    } as? ArrayList<T>
}

inline fun <reified T : Parcelable> Activity.intentParcelable(key: String): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(key, T::class.java)
    } else {
        intent.getParcelableExtra(key) as? T
    }
}

inline fun <reified T : Parcelable> Activity.intentParcelableArrayList(name: String): ArrayList<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableArrayListExtra(name, T::class.java)
    } else {
        intent.getParcelableArrayListExtra(name)
    }
}

/**
 * Fragment 没有自己的 Intent，数据只能存在 arguments 这个 Bundle 里
 */
fun Fragment.intentString(key: String, default: String = ""): String {
    return arguments?.getString(key) ?: default
}

fun Fragment.intentInt(key: String, default: Int = 0): Int {
    return arguments?.getInt(key, default) ?: default
}

fun Fragment.intentLong(key: String, default: Long = 0L): Long {
    return arguments?.getLong(key, default) ?: default
}

fun Fragment.intentFloat(key: String, default: Float = 0f): Float {
    return arguments?.getFloat(key, default) ?: default
}

fun Fragment.intentDouble(key: String, default: Double = 0.0): Double {
    return arguments?.getDouble(key, default) ?: default
}

fun Fragment.intentBoolean(key: String, default: Boolean = false): Boolean {
    return arguments?.getBoolean(key, default) ?: default
}

fun Fragment.intentStringArrayList(key: String, default: ArrayList<String> = arrayListOf()): ArrayList<String> {
    return arguments?.getStringArrayList(key) ?: default
}

inline fun <reified T : Serializable> Fragment.intentSerializable(key: String): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arguments?.getSerializable(key, T::class.java)
    } else {
        arguments?.getSerializable(key) as? T
    }
}

inline fun <reified T : Serializable> Fragment.intentSerializableArrayList(name: String): ArrayList<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arguments?.getSerializable(name, ArrayList::class.java)
    } else {
        arguments?.getSerializable(name)
    } as? ArrayList<T>
}

inline fun <reified T : Parcelable> Fragment.intentParcelable(key: String): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arguments?.getParcelable(key, T::class.java)
    } else {
        arguments?.getParcelable(key)
    }
}

inline fun <reified T : Parcelable> Fragment.intentParcelableArrayList(name: String): ArrayList<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arguments?.getParcelableArrayList(name, T::class.java)
    } else {
        arguments?.getParcelableArrayList(name)
    }
}

/**
 * 页面广播
 * 1) RECEIVER_EXPORTED 和 RECEIVER_NOT_EXPORTED 是 Android 13+ 注册广播时唯一需要选择的两个参数，没有其他常用替代值，否则报错 IllegalArgumentException
 * 2) Context.RECEIVER_EXPORTED -> 表示可以接收应用外部广播
 *    Context.RECEIVER_NOT_EXPORTED -> 应用内部广播
 * 3) Android 13+ 要求显式设置 android:exported="true/false"，无默认；
 *    Android 13- 默认 android:exported="true"（等价于 RECEIVER_EXPORTED）
 * 4) 使用
 * mActivity.doOnReceiver(receiver, IntentFilter().apply {
 *   addAction(RECEIVER_USB)
 *   addAction(RECEIVER_USB_ATTACHED)
 *   addAction(RECEIVER_USB_DETACHED)
 * })
 */
@SuppressLint("UnspecifiedRegisterReceiverFlag")
fun Context?.doOnReceiver(owner: LifecycleOwner?, receiver: BroadcastReceiver, intentFilter: IntentFilter, isExported: Boolean = true, end: () -> Unit = {}) {
    this ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        // 13+ 必须显式指定，二选一
        val flag = if (isExported) Context.RECEIVER_EXPORTED else Context.RECEIVER_NOT_EXPORTED
        registerReceiver(receiver, intentFilter, flag)
    } else {
        // 13- 默认导出，如需不导出需在清单文件配置 android:exported="false"
        registerReceiver(receiver, intentFilter)
    }
    owner.doOnDestroy {
        try {
            unregisterReceiver(receiver)
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            end()
        }
    }
}

fun FragmentActivity?.doOnReceiver(receiver: BroadcastReceiver, intentFilter: IntentFilter, isExported: Boolean = true, end: () -> Unit = {}) {
    doOnReceiver(this, receiver, intentFilter, isExported, end)
}

/**
 * 可在协程类里传入 AppComActivity，然后 init{} 方法里调取，销毁内部的 Job
 */
inline fun Lifecycle?.doOnDestroy(crossinline func: () -> Unit) {
    this ?: return
    addObserver(object : LifecycleEventObserver {
        override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
            when (event) {
                Lifecycle.Event.ON_DESTROY -> {
                    func()
                    source.lifecycle.removeObserver(this)
                }
                else -> {}
            }
        }
    })
}

inline fun AppCompatActivity?.doOnDestroy(crossinline func: () -> Unit) = this?.lifecycle?.doOnDestroy(func)

inline fun Fragment?.doOnDestroy(crossinline func: () -> Unit) = this?.lifecycle?.doOnDestroy(func)

inline fun LifecycleOwner?.doOnDestroy(crossinline func: () -> Unit) = this?.lifecycle?.doOnDestroy(func)

inline fun ViewDataBinding?.doOnDestroy(crossinline func: () -> Unit) = this?.lifecycleOwner?.doOnDestroy(func)