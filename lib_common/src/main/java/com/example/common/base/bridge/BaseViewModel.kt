package com.example.common.base.bridge

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import com.example.common.base.BaseActivity
import com.example.common.base.BaseBottomSheetDialogFragment
import com.example.common.base.BaseFragment
import com.example.common.base.BaseTopSheetDialogFragment
import com.example.common.base.page.Paging
import com.example.common.base.page.getEmptyLayout
import com.example.common.event.Event
import com.example.common.event.EventBus
import com.example.common.utils.manager.AppManager
import com.example.common.utils.manager.JobManager
import com.example.common.utils.permission.PermissionHelper
import com.example.common.widget.EmptyLayout
import com.example.common.widget.dialog.AppDialog
import com.example.common.widget.xrecyclerview.XRecyclerView
import com.example.common.widget.xrecyclerview.refresh.finishRefreshing
import com.example.common.widget.xrecyclerview.refresh.getPullAnimDuration
import com.example.framework.utils.function.value.orTrue
import com.example.framework.utils.function.value.orZero
import com.example.framework.utils.function.view.fade
import com.example.framework.utils.logA
import com.scwang.smart.refresh.layout.SmartRefreshLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty

/**
 * Created by WangYanBin on 2020/6/3.
 * 1) 所有 ViewModel 的基类，将本该属于 BaseActivity 的部分逻辑和操作 View 的相关方法放入该类实现
 * 2) 注入 BaseView，LifecycleOwner，开发的时候可以随时存取和调用基类 Activity 的基础控件和方法
 * LifecycleObserver -> 观察宿主的生命周期
 * public class VideoPlayer {
 *     private final LifecycleOwner lifecycleOwner;
 *     private String videoUrl;
 *
 *     // 构造函数接收一个 LifecycleOwner
 *     public VideoPlayer(LifecycleOwner owner, String videoUrl) {
 *         this.lifecycleOwner = owner;
 *         this.videoUrl = videoUrl;
 *         // 将自身作为观察者注册到 LifecycleOwner 的 Lifecycle 上
 *         owner.getLifecycle().addObserver(new MyLifecycleObserver());
 *     }
 *
 *     public void play() {
 *         // 播放视频的逻辑
 *         System.out.println("Playing video: " + videoUrl);
 *     }
 *
 *     public void pause() {
 *         // 暂停视频的逻辑
 *         System.out.println("Paused video: " + videoUrl);
 *     }
 *
 *     public void release() {
 *         // 释放资源的逻辑
 *         System.out.println("Released video resources for: " + videoUrl);
 *     }
 *
 *     // 内部类，作为真正的观察者
 *     private class MyLifecycleObserver implements LifecycleObserver {
 *
 *         @OnLifecycleEvent(Lifecycle.Event.ON_RESUME)
 *         public void onResume() {
 *             // 当 LifecycleOwner (如 Activity) 进入前台时，开始播放
 *             play();
 *         }
 *
 *         @OnLifecycleEvent(Lifecycle.Event.ON_PAUSE)
 *         public void onPause() {
 *             // 当 LifecycleOwner 进入后台时，暂停播放
 *             pause();
 *         }
 *
 *         @OnLifecycleEvent(Lifecycle.Event.ON_DESTROY)
 *         public void onDestroy() {
 *             // 当 LifecycleOwner 销毁时，释放资源
 *             release();
 *             // 注意：在 ON_DESTROY 事件中，LifecycleOwner 已经即将销毁，
 *             // 此时不应再调用 getLifecycle() 或其他可能访问其状态的方法。
 *         }
 *     }
 * }
 */
@SuppressLint("StaticFieldLeak")
abstract class BaseViewModel : ViewModel(), DefaultLifecycleObserver {
    // 基础引用
    private var weakActivity: WeakReference<FragmentActivity?>? = null // 引用的activity
    private var weakView: WeakReference<BaseView?>? = null // 基础UI操作
    // 部分 view 的操作交予 ViewModel 去操作，不必让 activity 去操作
    private var weakEmpty: WeakReference<EmptyLayout?>? = null // 遮罩UI
    private var weakRecycler: WeakReference<XRecyclerView?>? = null // 列表UI
    private var weakRefresh: WeakReference<SmartRefreshLayout?>? = null // 刷新控件
    private var weakLifecycleOwner: WeakReference<LifecycleOwner?>? = null // 全局生命周期订阅
    // 分页
    private val paging by lazy { Paging() }
    // 全局倒计时时间点
    protected var lastRefreshTime = 0L
    // 基础的注入参数
    protected val mActivity: FragmentActivity? get() = weakActivity?.get() ?: AppManager.currentActivity() as? FragmentActivity
    protected val mContext: Context? get() = mActivity
    protected val mView: BaseView? get() = weakView?.get()
    // 获取对应的控件/分页类/生命周期订阅者/类名
    protected val mEmpty get() = weakEmpty?.get()
    protected val mRecycler get() = weakRecycler?.get()
    protected val mRefresh get() = weakRefresh?.get()
    protected val mLifecycleOwner get() = weakLifecycleOwner?.get()
    protected val mClassName get() = javaClass.simpleName.lowercase(Locale.getDefault())
    // 弹框/获取权限/协程管理类/ViewModel命名
    protected val mDialog by lazy { mActivity?.let { AppDialog(it) } }
    protected val mPermission by lazy { mActivity?.let { PermissionHelper(it) } }
    protected val mJobManager by lazy { mLifecycleOwner?.let { JobManager(it) } }

    // <editor-fold defaultstate="collapsed" desc="构造和内部方法">
    fun initialize(activity: FragmentActivity?, view: BaseView?) {
        this.weakActivity = WeakReference(activity)
        this.weakView = WeakReference(view)
    }

    /**
     * 绑定页面空布局、列表、下拉刷新控件
     * @param view 根控件：FrameLayout/EmptyLayout/XRecyclerView/SmartRefreshLayout
     * @param refresh 外部独立下拉刷新控件（优先级最高，会覆盖从view内部自动解析出的刷新
     */
    fun setExtraView(view: View?, refresh: SmartRefreshLayout? = null) {
        view ?: return
        // 临时缓存，统一收集解析结果，refresh 仅存放从 view 自动解析到的刷新
        var tempEmpty: EmptyLayout? = null
        var tempRecycler: XRecyclerView? = null
        var tempRefresh: SmartRefreshLayout? = null
        // 处理 view 的类型，设置 weakEmpty 和 weakRecycler
        when (view) {
            // 传入 BaseTitleActivity 中写好的容器 viewGroup
            is FrameLayout -> {
                tempEmpty = view.getEmptyLayout(1)
                tempEmpty?.setFullScreenOffset(true)
            }
            // 界面上绘制好empty
            is EmptyLayout -> {
                tempEmpty = view
            }
            // 传入用于刷新的empty
            is XRecyclerView -> {
                tempRecycler = view
                tempEmpty = view.empty
                // 仅提取控件内置刷新，不做覆盖判断
                if (view.isRefreshEnabled()) tempRefresh = view.refresh
            }
            // 外层下拉刷新的控件
            is SmartRefreshLayout -> {
                tempRefresh = view
            }
        }
        // 外部传入refresh > 自动解析的刷新
        val finalRefresh = refresh ?: tempRefresh
        // 仅非空控件才创建WeakReference，null直接赋值，减少对象分配
        weakEmpty = tempEmpty?.let { WeakReference(it) }
        weakRecycler = tempRecycler?.let { WeakReference(it) }
        weakRefresh = finalRefresh?.let { WeakReference(it) }
    }

    /**
     * 当前列表内的数据
     */
    fun setCurrentCount(currentCount: Int?) {
        paging.currentCount = currentCount.orZero
        reset(hasNextPage())
    }

    /**
     * 设置当前总记录数
     */
    fun setTotalCount(totalCount: Int?) {
        if (!paging.hasRefresh) return
        paging.totalCount = totalCount.orZero
    }

    /**
     * 获取当前页数
     */
    fun getCurrentPage(): String {
        return paging.currentPage.toString()
    }

    /**
     * 当前列表数额
     */
    fun currentCount(): Int {
        return paging.currentCount
    }

    /**
     * 当前是否是刷新
     */
    fun hasRefresh(): Boolean {
        return paging.hasRefresh
    }

    /**
     * 是否有下一页
     */
    fun hasNextPage(): Boolean {
        return paging.hasNextPage()
    }

    /**
     * 刷新监听
     */
    fun onRefresh(listener: () -> Unit = {}) {
        paging.onRefresh(listener)
    }

    /**
     * 加载更多监听
     */
    fun onLoad(listener: (noMore: Boolean) -> Unit = {}) {
        paging.onLoad(listener)
    }

    /**
     * 此次请求失败
     */
    fun onError() {
        paging.onError()
    }

    /**
     * 空布局监听
     */
    fun setOnEmptyRefreshListener(listener: ((result: Boolean) -> Unit)) {
        mEmpty?.setOnEmptyRefreshListener {
            listener.invoke(it)
        }
    }

    /**
     * empty布局操作
     */
    fun loading() {
        finishRefreshing()
        mEmpty?.loading()
    }

    fun empty(resId: Int? = null, resText: Int? = null, resRefreshText: Int? = null, iconWidth: Int? = null, iconHeight: Int? = null) {
        finishRefreshing()
        mEmpty?.empty(resId, resText, resRefreshText, iconWidth, iconHeight)
    }

    fun error(resId: Int? = null, resText: Int? = null, resRefreshText: Int? = null, iconWidth: Int? = null, iconHeight: Int? = null) {
        finishRefreshing()
        mEmpty?.error(resId, resText, resRefreshText, iconWidth, iconHeight)
    }

    /**
     * 带刷新或者空白布局的列表/详情页再接口交互结束时直接在对应的viewmodel调用该方法
     * hasNextPage是否有下一页
     */
    fun reset(hasNextPage: Boolean? = true) {
        finishRefreshing(hasNextPage)
        val recycler = mRecycler // 缓存变量，减少重复调用
        if (recycler != null && currentCount() != 0 || recycler == null) {
            mEmpty?.fade(300)
        }
    }

    private fun finishRefreshing(hasNextPage: Boolean? = true) {
        mRefresh?.finishRefreshing(!hasNextPage.orTrue)
    }

    /**
     * 自动刷新控件浮现，记得setExtraView
     */
    protected suspend fun autoRefresh() {
        delay(mRefresh?.getPullAnimDuration().orZero)
    }

    /**
     * 协程一旦启动，内部不调用cancel是会一直存在的，故而加一个管控
     */
    protected fun Job.manageJob(key: String? = null) {
        val methodName = object {}.javaClass.enclosingMethod?.name ?: "unknown"
        val mJobKey = "${mClassName}::${if (!key.isNullOrEmpty()) key else methodName}"
        mJobKey.logA("manageJob")
        mJobManager?.manageJob(this, mJobKey)
    }

    override fun onCleared() {
        super.onCleared()
        runCatching {
            weakActivity?.clear()
            weakView?.clear()
            weakEmpty?.clear()
            weakRecycler?.clear()
            weakRefresh?.clear()
            weakLifecycleOwner?.clear()
        }.onFailure { e ->
            // 处理清除 WeakReference 时的异常
            e.printStackTrace()
        }
    }
    // </editor-fold>

    // <editor-fold defaultstate="collapsed" desc="订阅相关">
    protected open fun Event.onEvent() {
    }

    protected open fun isEventBusEnabled(): Boolean {
        return false
    }
    // </editor-fold>

    // <editor-fold defaultstate="collapsed" desc="生命周期回调">
    override fun onCreate(owner: LifecycleOwner) {
        super.onCreate(owner)
        weakLifecycleOwner = WeakReference(owner)
        if (isEventBusEnabled()) {
            EventBus.instance.subscribe(owner) {
                it.onEvent()
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        super.onStart(owner)
    }

    override fun onResume(owner: LifecycleOwner) {
        super.onResume(owner)
    }

    override fun onPause(owner: LifecycleOwner) {
        super.onPause(owner)
    }

    override fun onStop(owner: LifecycleOwner) {
        super.onStop(owner)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        super.onDestroy(owner)
    }
    // </editor-fold>

}

/**
 * ViewModel 协程启动扩展，基于 [viewModelScope.launch]
 * 页面销毁时 viewModelScope 会自动取消，避免内存泄漏
 * @param context 额外协程上下文，默认 [EmptyCoroutineContext]
 * @param start 协程启动模式，默认 [CoroutineStart.DEFAULT]
 * @param block 协程执行体
 */
fun ViewModel.launch(
    context: CoroutineContext = EmptyCoroutineContext,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit
) = viewModelScope.launch(context, start, block)

/**
 * 包装一块在 coroutineScope 中执行的并行任务，返回单值 Flow
 * 作用等价于：
 * flow {
 *     coroutineScope {
 *         // 一堆 async、awaitAll 并行请求
 *     }
 * }
 * 规则：scope 内任意子协程（async）抛出异常 → 整体取消、Flow 抛出异常
 */
fun <T> flowOfCoroutine(
    block: suspend CoroutineScope.() -> T
): Flow<T> = flow {
    val result = coroutineScope(block)
    emit(result)
}

/**
 * 并行任务包装 Flow，使用 supervisorScope 策略，内部多个 async 并行，子协程异常互不扩散
 * 注意：如果 block 本身直接抛出异常，Flow 依然会抛出异常。
 */
fun <T> flowOfSupervisor(
    block: suspend CoroutineScope.() -> T
): Flow<T> = flow {
    val result = supervisorScope(block)
    emit(result)
}

///**
// * 1) launch：用来启动根任务，在 ViewModel 成员函数直接调用，开启一条任务流，用 viewModelScope 是合理的
// * 2) ViewModel.async：非常容易被不小心在任意 ViewModel 成员函数里调用，生成的 Deferred 永远绑定 viewModelScope 一旦把它抽到私有函数（像 `getUnreadAsync`）后续在 `coroutineScope{}` 内部调用这个成员函数，async 依然挂靠 viewModelScope，脱离局部结构化域，造成任务取消不一致的隐形 bug
// * 3) async 本质是子任务并行工具，async 不应该固定死绑定 viewModelScope。async 应该属于当前所在的局部 scope（`coroutineScope/supervisorScope`）在哪里并行就属于哪里。而 `launch` 在 ViewModdel 这里是根协程入口，固定 viewModelScope 是合理的
// *  launch {
// *     flow {
// *         // 如希望其中一个接口失败，其他接口继续跑完，不全部取消的时候换成 `supervisorScope`
// *         coroutineScope {}
// *     }
// *  }
// */
//fun <T> ViewModel.async(
//    context: CoroutineContext = EmptyCoroutineContext,
//    start: CoroutineStart = CoroutineStart.DEFAULT,
//    block: suspend CoroutineScope.() -> T
//) = viewModelScope.async(context, start, block)

/**
 * viewModel委托类
 * private val viewModel :MarketListViewModel by viewModels()
 */
class ViewModelDelegate<VM : BaseViewModel>(
    private val viewModelClass: Class<VM>,
    private val lifecycle: Lifecycle,
    private val owner: ViewModelStoreOwner,
    private val activity: FragmentActivity?,
    private val view: BaseView?
) : ReadOnlyProperty<Any, VM> {

    /**
     * 延迟初始化 ViewModel 实例。
     * 只有在首次访问时才会创建 ViewModel 实例，并进行必要的初始化操作。
     */
    private var lazyViewModel: Lazy<VM> = lazy {
        // 创建 ViewModel 实例
        val viewModel = ViewModelProvider(owner)[viewModelClass]
        // 将 ViewModel 注册为生命周期观察者
        lifecycle.addObserver(viewModel)
        // 初始化 ViewModel
        viewModel.initialize(activity, view)
        viewModel
    }

    /**
     * 获取 ViewModel 实例。
     * 调用该方法时会触发 lazyViewModel 的初始化（如果还未初始化）。
     */
    override fun getValue(thisRef: Any, property: KProperty<*>): VM {
        return lazyViewModel.value
    }
}

inline fun <reified VM : BaseViewModel> AppCompatActivity.viewModels(lifecycle: Lifecycle = this.lifecycle, owner: ViewModelStoreOwner = this): ViewModelDelegate<VM> {
    val view: BaseView = if (this is BaseActivity<*>) {
        this
    } else {
        throw IllegalArgumentException("Unsupported Activity type: ${this::class.simpleName}")
    }
    return ViewModelDelegate(VM::class.java, lifecycle, owner, this, view)
}

inline fun <reified VM : BaseViewModel> Fragment.viewModels(lifecycle: Lifecycle = this.lifecycle, owner: ViewModelStoreOwner = this): ViewModelDelegate<VM> {
    val view: BaseView = when (this) {
        is BaseFragment<*> -> this
        is BaseTopSheetDialogFragment<*> -> this
        is BaseBottomSheetDialogFragment<*> -> this
        else -> throw IllegalArgumentException("Unsupported Fragment type: ${this::class.simpleName}")
    }
    /**
     * Fragment 未附加到 Activity：在 Fragment 被创建之后，但还没调用 onAttach 方法与 Activity 关联时，activity 为 null。
     * Fragment 已从 Activity 分离：当 Fragment 调用 onDetach 方法和 Activity 分离后，activity 会变为 null。
     * Activity 被销毁：若 Activity 被销毁，Fragment 的 activity 属性也会变成 null。
     */
    return ViewModelDelegate(VM::class.java, lifecycle, owner, activity, view)
}