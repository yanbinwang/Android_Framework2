package com.example.common.base

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.result.ActivityResult
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.WindowInsetsCompat
import androidx.databinding.ViewDataBinding
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import com.app.hubert.guide.NewbieGuide
import com.app.hubert.guide.listener.OnGuideChangedListener
import com.app.hubert.guide.listener.OnPageChangedListener
import com.app.hubert.guide.model.GuidePage
import com.example.common.R
import com.example.common.base.bridge.BaseImpl
import com.example.common.base.bridge.BaseView
import com.example.common.base.page.navigation
import com.example.common.event.Event
import com.example.common.event.EventBus
import com.example.common.utils.DataBooleanCache
import com.example.common.utils.function.color
import com.example.common.utils.function.registerResultWrapper
import com.example.common.utils.manager.AppManager
import com.example.common.utils.permission.PermissionHelper
import com.example.common.utils.removeNavigationBarDrawable
import com.example.common.utils.setNavigationBarDrawable
import com.example.common.utils.setNavigationBarLightMode
import com.example.common.utils.setStatusBarLightMode
import com.example.common.widget.dialog.AppDialog
import com.example.common.widget.dialog.LoadingDialog
import com.example.common.widget.textview.edittext.SpecialEditText
import com.example.framework.utils.builder.TimerBuilder.Companion.schedule
import com.example.framework.utils.function.doOnDestroy
import com.example.framework.utils.function.value.currentTimeNano
import com.example.framework.utils.function.value.orFalse
import com.example.framework.utils.function.view.hideSoftInputFromWindow
import com.example.framework.utils.logE
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.gyf.immersionbar.ImmersionBar
import java.lang.ref.WeakReference
import java.lang.reflect.ParameterizedType
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 底部弹框使用的dialog
 * 1) 不可滑动关闭
 * dialog?.setCanceledOnTouchOutside(false)
 * dialog?.setCancelable(false)
 * 2) 外部赋值
 * 每次都会重新新建,只需 setParams 其余会再走一次 initView (BaseTopSheetDialogFragment同理)
 * show()
 *     → onAttach
 *     → onCreate
 *     → onCreateView（反射inflate binding）
 *     → onViewCreated → initView() / initEvent() / initData()
 *     → onStart → dialog显示
 * dismiss() // dismissAllowingStateLoss()
 *     → onDestroyView
 *         → mBinding.unbind() ✅
 *         → liveData订阅全部清理
 *         → 软键盘、insets监听清理
 *     → onDestroy
 * Fragment实例被销毁，对象回收
 * 再次 show()：必须重新 new 子类实例，完整从头再来一遍，再次执行 onCreateView + onViewCreated + initView
 */
@Suppress("UNCHECKED_CAST")
abstract class BaseBottomSheetDialogFragment<VDB : ViewDataBinding> : BottomSheetDialogFragment(), BaseImpl, BaseView {
    val mDialog by lazy { mActivity?.let { AppDialog(it) } }
    val mPermission by lazy { mActivity?.let { PermissionHelper(it) } }
    val mActivity: FragmentActivity? get() { return WeakReference(activity).get() ?: AppManager.currentActivity() as? FragmentActivity }
    val mClassName get() = javaClass.simpleName.lowercase(Locale.getDefault())
    protected var mBinding: VDB? = null
    protected var mContext: Context? = null
    protected val mResultWrapper = registerResultWrapper()
    protected val mActivityResult = mResultWrapper.registerResult { onActivityResultListener?.invoke(it) }
    private var showTime = 0L
    private var onWindowInsetsChanged: ((insets: WindowInsetsCompat) -> Unit)? = null
    private var onActivityResultListener: ((result: ActivityResult) -> Unit)? = null
    private val immersionBar by lazy { ImmersionBar.with(this) }
    private val loadingDialog by lazy { mActivity?.let { LoadingDialog(it) } }
    private val dataManager by lazy { ConcurrentHashMap<MutableLiveData<*>, Observer<Any?>>() }
    private val isShow: Boolean get() = dialog?.isShowing.orFalse && !isRemoving

    // <editor-fold defaultstate="collapsed" desc="基类方法">
    override fun onAttach(context: Context) {
        super.onAttach(context)
        mContext = context
        activity.doOnDestroy {
            onHostActivityDestroy()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isEventBusEnabled()) {
            EventBus.instance.subscribe(this) {
                it.onEvent()
            }
        }
//        if (isCollectEnabled()) {
//            EventBus.instance.collect(this) {
//                this@BaseBottomSheetDialogFragment.onCollect()
//            }
//        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
//        if (isMainThread) {
//            AutoSizeConfig.getInstance()
//                .setScreenWidth(screenWidth)
//                .setScreenHeight(screenHeight)
//            AutoSizeCompat.autoConvertDensityOfGlobal(resources)
//        }
        return if (isBindingEnabled()) {
            try {
                val superclass = javaClass.genericSuperclass
                val aClass = (superclass as? ParameterizedType)?.actualTypeArguments?.get(0) as? Class<*>
                val method = aClass?.getDeclaredMethod("inflate", LayoutInflater::class.java, ViewGroup::class.java, Boolean::class.javaPrimitiveType)
                mBinding = method?.invoke(null, inflater, container, false) as? VDB
                mBinding?.lifecycleOwner = viewLifecycleOwner
                mBinding?.root
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        } else {
            null
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return object : BottomSheetDialog(requireContext(), R.style.TransparentBottomSheetStyle) {
            // 点击 EditText 之外的部分关闭软键盘
            private var flagMove = false

            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> flagMove = false
                    MotionEvent.ACTION_MOVE -> flagMove = true
                    MotionEvent.ACTION_UP -> {
                        if (!flagMove) {
                            val v = currentFocus
                            if (isShouldHideInput(v, ev)) {
                                clearEditTextFocus(v)
//                                hideInputMethod(v)
                                v.hideSoftInputFromWindow()
                            }
                            return super.dispatchTouchEvent(ev)
                        }
                    }
                }
                // 必不可少，否则所有的组件都不会有 TouchEvent 了
                return if (window?.superDispatchTouchEvent(ev).orFalse) true else onTouchEvent(ev)
            }

//            protected fun hideInputMethod(v: View?) {
////                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
//                val imm = ContextCompat.getSystemService(context, InputMethodManager::class.java)
//                imm?.hideSoftInputFromWindow(v?.windowToken, 0)
//            }

            override fun dismiss() {
//                hideSoftKeyboard()
                mBinding?.root.hideSoftInputFromWindow(InputMethodManager.HIDE_NOT_ALWAYS)
                super.dismiss()
            }

//            protected fun hideSoftKeyboard() {
//                val imm = mContext?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
//                imm?.hideSoftInputFromWindow(mBinding?.root?.windowToken, InputMethodManager.HIDE_NOT_ALWAYS)
//            }

            /**
             * 设置 EditText 失去焦点
             */
            private fun clearEditTextFocus(view: View?) {
                if (view != null && view is EditText) {
                    view.clearFocus()
                }
            }

            /**
             * 判断是否应该隐藏软键盘
             */
            private fun isShouldHideInput(v: View?, event: MotionEvent): Boolean {
                if (v != null && (v is EditText || v is AppCompatEditText || v is SpecialEditText)) {
                    val leftTop = intArrayOf(0, 0)
                    val width: Int
                    val height: Int
                    // 获取输入框当前的 location 位置
                    val parent = v.findSpecialEditTextParent(5)
                    if (parent != null) {
                        parent.getLocationInWindow(leftTop)
                        height = parent.height
                        width = parent.width
                    } else {
                        v.getLocationInWindow(leftTop)
                        height = v.height
                        width = v.width
                    }
                    val left = leftTop[0]
                    val top = leftTop[1]
                    val bottom = top + height
                    val right = left + width
                    // 点击的是输入框区域，保留点击 EditText 的事件
                    return !(event.rawX.toInt() in left..right && event.rawY.toInt() in top..bottom)
                }
                return false
            }

            private fun View.findSpecialEditTextParent(maxTimes: Int): View? {
                var view = this
                (0..maxTimes).forEach { _ ->
                    if (view is SpecialEditText) return view
                    view = view.parent as? View ?: return null
                }
                return null
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initView(savedInstanceState)
        initEvent()
        initData()
    }

    override fun show(manager: FragmentManager, tag: String?) {
        if (Looper.myLooper() == null || Looper.myLooper() != Looper.getMainLooper()) return
        if (isAdded) return
        if (isShow) return
        if (activity?.isFinishing.orFalse) return
        if (manager.findFragmentByTag(tag) != null) return
        if (manager.isDestroyed) return
        // 防止因为意外情况连续call两次show，设置500毫秒的最低间隔
        if (currentTimeNano - showTime < 500) return
        showTime = currentTimeNano
        try {
            super.show(manager, tag)
        } catch (e: Exception) {
            e.logE()
        }
    }

    override fun dismiss() {
        try {
            super.dismissAllowingStateLoss()
        } catch (e: Exception) {
            e.logE()
        }
    }

    protected open fun isBindingEnabled(): Boolean {
        return true
    }

    protected open fun onHostActivityDestroy() {
        dismiss()
    }

    override fun initImmersionBar(statusBarDark: Boolean, navigationBarDark: Boolean, navigationBarColor: Int) {
        super.initImmersionBar(statusBarDark, navigationBarDark, navigationBarColor)
        dialog?.window?.apply {
            setStatusBarLightMode(statusBarDark)
            setNavigationBarLightMode(navigationBarDark)
            setNavigationBarDrawable(navigationBarColor) {
                onWindowInsetsChanged?.invoke(it)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isNavigationBarContrastEnforced = false
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            immersionBar?.apply {
                reset()
                statusBarDarkFont(statusBarDark, 0.2f)
                navigationBarDarkIcon(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) navigationBarDark else false, 0.2f)
                init()
            }
        }
    }

    override fun initView(savedInstanceState: Bundle?) {
        initImmersionBar(false)
    }

    override fun initEvent() {
    }

    override fun initData() {
    }

    override fun onStart() {
        super.onStart()
        // 设置软键盘不自动弹出
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
//        //本身完全弹出
//        (view?.parent as? View)?.let {
//            runCatching {
//                BottomSheetBehavior.from(it).peekHeight = screenHeight
//            }
//        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        dialog?.window?.removeNavigationBarDrawable()
        clearOnActivityResultListener()
        clearOnWindowInsetsChanged()
        for ((liveData, obs) in dataManager) {
            liveData.removeObserver(obs)
        }
        dataManager.clear()
        mActivityResult.unregister()
        mBinding?.unbind()
    }
    // </editor-fold>

    // <editor-fold defaultstate="collapsed" desc="页面管理方法">
    protected fun <T> MutableLiveData<T>?.observe(block: T.() -> Unit) {
        this ?: return
        dataManager[this]?.let { oldObserver ->
            removeObserver(oldObserver)
        }
        val storeObserver = Observer<Any?> { value ->
            if (value != null) {
                (value as? T)?.let {
                    block(it)
                }
            }
        }
        dataManager[this] = storeObserver
        observe(viewLifecycleOwner, storeObserver)
    }

    protected fun setOnActivityResultListener(onActivityResultListener: ((result: ActivityResult) -> Unit)) {
        this.onActivityResultListener = onActivityResultListener
    }

    protected fun clearOnActivityResultListener() {
        onActivityResultListener = null
    }

    protected fun setOnWindowInsetsChanged(onWindowInsetsChanged: (insets: WindowInsetsCompat) -> Unit) {
        this.onWindowInsetsChanged = onWindowInsetsChanged
    }

    protected fun clearOnWindowInsetsChanged() {
        onWindowInsetsChanged = null
    }

    open fun show(manager: FragmentManager) {
        val tag = javaClass.simpleName.lowercase(Locale.getDefault())
        show(manager, tag)
    }
    // </editor-fold>

    // <editor-fold defaultstate="collapsed" desc="订阅相关">
    protected open fun Event.onEvent() {
    }

    protected open fun isEventBusEnabled(): Boolean {
        return false
    }

//    protected open suspend fun CoroutineScope.onCollect() {
//    }
//
//    protected open fun isCollectEnabled(): Boolean {
//        return false
//    }
    // </editor-fold>

    // <editor-fold defaultstate="collapsed" desc="BaseView实现方法-初始化一些工具类和全局的订阅">
    override fun showDialog(flag: Boolean, second: Long, block: () -> Unit) {
        loadingDialog?.apply { setDialogCancelable(flag) }?.show()
        if (second > 0) {
            schedule({
                hideDialog()
                block.invoke()
            }, second)
        }
    }

    override fun hideDialog() {
        loadingDialog?.dismiss()
    }

    override fun showGuide(label: String, isOnly: Boolean, vararg pages: GuidePage, guideListener: OnGuideChangedListener?, pageListener: OnPageChangedListener?) {
        val labelTag = DataBooleanCache(label)
        if (!labelTag.get()) {
            if (isOnly) labelTag.set(true)
            val builder = NewbieGuide.with(this)
                .setLabel(label)
                .setOnGuideChangedListener(guideListener)
                .setOnPageChangedListener(pageListener)
                .alwaysShow(true)
            for (page in pages) {
                page.backgroundColor = color(R.color.bgOverlay)
                builder.addGuidePage(page)
            }
            builder.show()
        }
    }

    override fun navigation(path: String, vararg params: Pair<String, Any?>?, options: ActivityOptionsCompat?): Activity? {
        mActivity?.navigation(path, params = params, activityResultValue = mActivityResult, options = options)
        return mActivity
    }
    // </editor-fold>

}