package com.example.framework.utils.function.view

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.ViewTreeObserver
import android.view.Window
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.RotateAnimation
import android.view.animation.TranslateAnimation
import android.view.inputmethod.InputMethodManager
import android.widget.BaseExpandableListAdapter
import android.widget.ExpandableListView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AnimRes
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.annotation.LayoutRes
import androidx.annotation.StringRes
import androidx.cardview.widget.CardView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.animation.doOnEnd
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.example.framework.utils.function.color
import com.example.framework.utils.function.dimen
import com.example.framework.utils.function.doOnDestroy
import com.example.framework.utils.function.drawable
import com.example.framework.utils.function.font
import com.example.framework.utils.function.getTypedDrawable
import com.example.framework.utils.function.inflate
import com.example.framework.utils.function.string
import com.example.framework.utils.function.value.orZero
import com.example.framework.utils.logA
import com.google.android.material.appbar.AppBarLayout
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

//------------------------------------view扩展函数类------------------------------------
/**
 * 防重复点击，默认间隔 500ms
 */
fun View?.click(timeMS: Long = 500L, click: (v: View) -> Unit) {
    if (this == null) return
    this.setOnClickListener(object : OnMultiClickListener(timeMS, click) {})
}

/**
 * 传入 null 清空点击监听；非 null 使用默认 500ms 防抖
 */
fun View?.click(click: ((v: View) -> Unit)?) {
    if (click == null) {
        clearClick()
    } else {
        click(500L, click)
    }
}

/**
 * 将同一个点击回调，批量绑定给多个 View
 * ({ v: View ->
 *     // 统一点击逻辑
 *     when(v.id) {
 *         R.id.btnA -> {}
 *         R.id.btnB -> {}
 *     }
 * }).clicks(btnA, btnB
 */
fun ((View) -> Unit).clicks(vararg views: View?, timeMS: Long = 500L) {
    val listener = object : OnMultiClickListener(timeMS) {
        override fun onMultiClick(v: View) {
            this@clicks(v)
        }
    }
    views.forEach { view ->
        view?.setOnClickListener(listener)
    }
}

/**
 * 将同一个 OnClickListener 批量绑定给多个 View
 * 共用同一个 listener 实例，所有 View 共享同一个防抖时间戳
 */
fun View.OnClickListener.clicks(vararg views: View?, timeMS: Long = 500L) {
    val listener = object : OnMultiClickListener(timeMS) {
        override fun onMultiClick(v: View) {
            this@clicks.onClick(v)
        }
    }
    views.forEach { view ->
        view?.setOnClickListener(listener)
    }
}

/**
 * 清空点击监听，置空 listener，并将 isClickable 置为 false
 * 会覆盖 View 原有的 isClickable 属性
 */
fun View?.clearClick() {
    if (this == null) return
    this.setOnClickListener(null)
    this.isClickable = false
}

/**
 * 显示
 */
fun View?.visible() {
    if (this == null) return
    if (isVisible) return
    this.visibility = View.VISIBLE
}

/**
 * 不显示
 */
fun View?.invisible() {
    if (this == null) return
    if (isInvisible) return
    this.visibility = View.INVISIBLE
}

/**
 * 隐藏
 */
fun View?.gone() {
    if (this == null) return
    if (isGone) return
    this.visibility = View.GONE
}

/**
 * 有效化
 */
fun View?.enable() {
    if (this == null) return
    if (isEnabled) return
    isEnabled = true
}

/**
 * 无效化
 */
fun View?.disable() {
    if (this == null) return
    if (!isEnabled) return
    isEnabled = false
}

/**
 * 是否存在
 */
fun View?.exist(): Boolean {
    if (this == null) return false
    return parent != null
}

/**
 * 删除自身
 */
fun View?.removeSelf() {
    if (this == null) return
    if (parent != null) {
        (parent as? ViewGroup)?.removeView(this)
    }
}

/**
 * 背景
 */
@SuppressLint("ResourceType")
fun View?.background(@DrawableRes bg: Int) {
    if (this == null) return
    if (bg < 0) return
    this.setBackgroundResource(bg)
}

/**
 * 清除背景
 */
fun View?.clearBackground() {
    if (this == null) return
    this.background = null
}

/**
 * 给 View 设置带圆角、按下、禁用状态的背景
 * @param normalColor 正常颜色
 * @param pressedColor 按下颜色
 * @param disabledColor 禁用颜色
 * @param radius 圆角半径
 */
fun View?.selectorRoundBackground(@ColorInt normalColor: Int, @ColorInt pressedColor: Int, @ColorInt disabledColor: Int, radius: Float) {
    if (this == null) return
    // 正常状态背景
    val normalDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(normalColor)
        cornerRadius = radius
    }
    // 按下状态背景
    val pressedDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(pressedColor)
        cornerRadius = radius
    }
    // 禁用状态背景
    val disabledDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(disabledColor)
        cornerRadius = radius
    }
    // 状态选择器（StateListDrawable）
    val stateListDrawable = StateListDrawable()
    // 添加状态：优先级 禁用 > 按下 > 正常
    stateListDrawable.addState(intArrayOf(-android.R.attr.state_enabled), disabledDrawable)
    stateListDrawable.addState(intArrayOf(android.R.attr.state_pressed), pressedDrawable)
    stateListDrawable.addState(intArrayOf(), normalDrawable)
    // 设置给 View
    this.background = stateListDrawable
}

/**
 * 设置 margin，单位 px
 * marginStart/marginEnd 是系统提供的「相对布局属性」，在 LTR/RTL 布局下，系统会自动映射到 leftMargin/rightMargin，无需手动赋值同步
 */
fun View?.margin(start: Int? = null, top: Int? = null, end: Int? = null, bottom: Int? = null) {
    if (this == null) return
    val lp = layoutParams as? ViewGroup.MarginLayoutParams ?: return
    start?.let {
        lp.marginStart = it
    }
    top?.let {
        lp.topMargin = it
    }
    end?.let {
        lp.marginEnd = it
    }
    bottom?.let {
        lp.bottomMargin = it
    }
    layoutParams = lp
}

fun View?.marginAll(margin: Int) {
    if (this == null) return
    margin(margin, margin, margin, margin)
}

/**
 * 获取 View 的 Margin，以默认左上右下（LTRB）的形式返回 IntArray，单位px
 * 1) 优先返回 marginStart/marginEnd（兼容 XML 设置的横向Margin）
 * 2) 纵向返回 marginTop/marginBottom，不受布局方向影响
 */
fun View?.marginLtrb(): IntArray {
    if (this == null) return intArrayOf(0, 0, 0, 0)
    // 获取MarginLayoutParams，获取失败则返回全0
    val layoutParams = this.layoutParams as? ViewGroup.MarginLayoutParams ?: return intArrayOf(0, 0, 0, 0)
    // 优先使用 marginStart/marginEnd，兜底 marginLeft/marginRight
    val resolvedStart = layoutParams.marginStart
    val resolvedEnd = layoutParams.marginEnd
    val resolvedTop = layoutParams.topMargin
    val resolvedBottom = layoutParams.bottomMargin
    // 严格对齐「左上右下」顺序返回
    return intArrayOf(resolvedStart, resolvedTop, resolvedEnd, resolvedBottom)
}

/**
 * 设置 padding 单位 px
 */
fun View?.padding(start: Int? = null, top: Int? = null, end: Int? = null, bottom: Int? = null) {
    if (this == null) return
    setPaddingRelative(start ?: paddingStart, top ?: paddingTop, end ?: paddingEnd, bottom ?: paddingBottom)
}

fun View?.paddingAll(padding: Int) {
    if (this == null) return
    setPaddingRelative(padding, padding, padding, padding)
}

/**
 * 获取 View 的 padding,以默认左上右下的形式返回
 * 1) XML中设置paddingHorizontal -> 代码中能取到值 paddingStart 和 paddingEnd
 * 2) XML中设置paddingVertical -> 代码中取到值 paddingTop 和 paddingBottom
 */
fun View?.paddingLtrb(): IntArray {
    if (this == null) return intArrayOf(0, 0, 0, 0)
    // 先判断是否启用相对内边距，再决定取值优先级
    val resolvedStart = if (isPaddingRelative) paddingStart else paddingLeft
    val resolvedEnd = if (isPaddingRelative) paddingEnd else paddingRight
    // 纵向取值保持不变，不受布局方向和相对内边距影响
    val resolvedTop = paddingTop
    val resolvedBottom = paddingBottom
    // 严格对齐「左上右下」
    return intArrayOf(resolvedStart, resolvedTop, resolvedEnd, resolvedBottom)
}

/**
 * 调整 View 大小
 * @param width  可使用 MATCH_PARENT 和 WRAP_CONTENT，传 null 或者不传为不变
 * @param height 可使用 MATCH_PARENT 和 WRAP_CONTENT，传 null 或者不传为不变
 */
fun View?.size(width: Int? = null, height: Int? = null) {
    if (this == null) return
    val lp = layoutParams
    height?.let { layoutParams?.height = it }
    width?.let { layoutParams?.width = it }
    layoutParams = lp ?: ViewGroup.LayoutParams(width ?: ViewGroup.LayoutParams.WRAP_CONTENT, height ?: ViewGroup.LayoutParams.WRAP_CONTENT)
}

/**
 * View 的 weight（仅在 LinearLayout 下生效）
 */
var View?.weight: Float
    get() {
        return (this?.layoutParams as? LinearLayout.LayoutParams)?.weight.orZero
    }
    set(value) {
        this ?: return
        (layoutParams as? LinearLayout.LayoutParams)?.weight = value
    }

/**
 * View 的 horizontalWeight（仅在 ConstraintLayout 下生效）
 */
var View?.horizontalWeight: Float
    get() {
        return (this?.layoutParams as? ConstraintLayout.LayoutParams)?.horizontalWeight.orZero
    }
    set(value) {
        this ?: return
        (layoutParams as? ConstraintLayout.LayoutParams)?.horizontalWeight = value
    }

/**
 * View 的 verticalWeight（仅在 ConstraintLayout 下生效）
 */
var View?.verticalWeight: Float
    get() {
        return (this?.layoutParams as? ConstraintLayout.LayoutParams)?.verticalWeight.orZero
    }
    set(value) {
        this ?: return
        (layoutParams as? ConstraintLayout.LayoutParams)?.verticalWeight = value
    }

/**
 * 设置 layoutGravity，只对 LinearLayout 和 FrameLayout 有效，有需要则自行添加其他 View
 */
var View?.layoutGravity: Int
    get() {
        return when (this?.parent) {
            is LinearLayout -> {
                (this.layoutParams as LinearLayout.LayoutParams).gravity
            }
            is FrameLayout -> {
                (this.layoutParams as FrameLayout.LayoutParams).gravity
            }
            else -> {
                Gravity.NO_GRAVITY
            }
        }
    }
    set(value) {
        when (this?.parent) {
            is LinearLayout -> {
                val lp = this.layoutParams as LinearLayout.LayoutParams
                lp.gravity = value
                this.layoutParams = lp
            }
            is FrameLayout -> {
                val lp = this.layoutParams as FrameLayout.LayoutParams
                lp.gravity = value
                this.layoutParams = lp
            }
            else -> {
            }
        }
    }

/**
 * 在视图层级中递归查找特定类型的父视图
 * 调用时不需要传入类对象，直接指定泛型类型即可
 * val recyclerView = view.findParentOfType<RecyclerView>()
 */
inline fun <reified T : ViewParent> View.findParentOfType(): T? {
    var mParent: ViewParent? = parent
    while (mParent != null) {
        if (mParent is T) {
            return mParent
        }
        mParent = mParent.parent
    }
    return null
}

/**
 * 调用时需要显式传入类对象作为参数(更适合需要与 Java 交互的场景)
 * val nestedScrollView = view.findParentOfType(NestedScrollView::class.java)
 */
fun <T : View> View.findParentOfType(clazz: Class<T>): T? {
    var mParent: ViewParent? = parent
    while (mParent != null) {
        if (clazz.isInstance(mParent)) {
            return mParent as T
        }
        mParent = mParent.parent
    }
    return null
}

/**
 * View 完成附加到窗口后执行一次性回调
 * 1) 已附加：立即执行回调
 * 2) 未附加：注册监听，在 onViewAttachedToWindow 后执行并移除
 * 3) 中途 detach：移除监听，不会继续等待
 * @param listener 附加到窗口后的回调
 */
inline fun <T : View> T?.doOnAttach(crossinline listener: (T) -> Unit) {
    if (this == null) return
    val targetView = this
    val hostAct = targetView.context as? Activity
    // 如果视图已经附加到窗口，直接调用回调函数
    if (targetView.isAttachedToWindow) {
        listener(targetView)
        return
    }
    // 如果视图还未附加到窗口，添加监听
    targetView.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                // View 归属的 Activity 已经销毁，不再执行业务回调
                if (hostAct?.isDestroyed == true || hostAct?.isFinishing == true) {
                    return
                }
                listener(targetView)
            }

            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
            }
        }
    )
}

/**
 * 在 layout 完毕之后进行计算处理
 */
inline fun <T : View> T?.doOnceAfterLayout(crossinline listener: (T) -> Unit) {
    if (this == null) return
    val targetView = this
    val hostAct = targetView.context as? Activity
    // 如果视图已经完成布局，直接调用回调函数
    if (targetView.isLaidOut) {
        listener(targetView)
        return
    }
    // 如果视图还未完成布局，添加监听器
    val observer = targetView.viewTreeObserver
    if (!observer.isAlive) return
    // 增加执行标记，防御队列积压多次回调
    var executed = false
    observer.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
            // 回调内重新拿真实observer实例，禁止使用外部缓存的observer
            val realObserver = targetView.viewTreeObserver
            try {
                if (realObserver.isAlive) {
                    realObserver.removeOnGlobalLayoutListener(this)
                }
            } catch (_: IllegalStateException) {
                // 竞争：observer瞬间死亡，忽略
            }
            if (executed) return
            executed = true
            // View 归属的 Activity 已经销毁，不再执行业务回调
            if (hostAct?.isDestroyed == true || hostAct?.isFinishing == true) {
                return
            }
            listener(targetView)
        }
    })
}

/**
 * 获取当前 View 树绑定的 [LifecycleOwner] 沿着View树向上查找tag标记的最近LifecycleOwner
 * 1) Activity 内 View：返回 Activity 本身
 * 2) Fragment 内 View：返回 fragment.viewLifecycleOwner（视图生命周期，onDestroyView销毁）
 * 3) 不要使用 view.context 强转 LifecycleOwner：
 *  (1) Fragment 中 view.context 是 Activity 上下文，会错误绑定 Activity 生命周期，造成内存泄漏
 *  (2) Application 上下文、ContextThemeWrapper 强转会抛异常
 *
 * 返回 null 常见场景：
 * 1) View 还未 attach到窗口
 * 2) View 已 attach，但 View 树还未完成 LifecycleOwner 绑定（如 onCreateView 早期）
 * 3) View 属于 Dialog/Toast，默认没有 setViewTreeLifecycleOwner
 * 4) ViewStub 未 inflate，视图不存在
 * 注意：find 返回非 null 一定代表 View 已 attach；但 attach 不等于一定能找到 LifecycleOwner
 */
fun View?.getLifecycleOwner(): LifecycleOwner? {
    return this?.findViewTreeLifecycleOwner()
}

/**
 * 获取视图在屏幕上的顶部位置距离屏幕顶部的长度
 * 1) location[0] 会被赋值为视图左上角的 x 坐标（水平位置）
 * 2) location[1] 会被赋值为视图左上角的 y 坐标（垂直位置）
 */
fun View?.getScreenLocation(): IntArray {
    this ?: return intArrayOf(0, 0)
    val location = IntArray(2)
    getLocationOnScreen(location)
    return location
}

/**
 * 唤起 IME，要求 View 预先已有焦点 [原 showSoftKeyboard]
 * 仅执行 showSoftInput，不会自动申请焦点；view 未获取焦点时大概率无效
 * 注意：
 * 1) 第二个参数 0 对应旧 SHOW_IMPLICIT，新版标记废弃，作为兼容兜底保留
 * 2) view 必须已经 attached 到窗口，否则可能不生效
 * 3) 想要稳定弹出：调用前先 requestFocus，必要时套 post
 * @param flags
 *  (1) InputMethodManager.SHOW_IMPLICIT
 *      隐式唤起：不是用户明确点击输入框触发，是程序自动唤起。
 *      系统会降低优先级，部分场景可能不弹出；会影响后续 hide 时 HIDE_IMPLICIT_ONLY 的判断
 *  (2) InputMethodManager.SHOW_FORCED
 *      强制唤起：提高优先级，强制弹出输入法；
 *      后续用 HIDE_NOT_ALWAYS 隐藏时，这种方式弹出来的键盘会被保留、不收
 */
fun View?.showSoftInput(flags: Int = 0) {
    if (this == null) return
    doOnAttach {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) 0 else flags)
    }
}

/**
 * 新版兼容唤起 IME：WindowInsetsControllerCompat
 * 优先 IME insets 方式；view 未 attach / 拿不到 window 时降级旧 IMM
 * 注意：仍建议提前 requestFocus；Dialog 需要等 window 就绪
 */
fun View?.showSoftInputCompat(window: Window) {
    this ?: return
    doOnAttach {
        val controller = WindowCompat.getInsetsController(window, this)
        controller.show(WindowInsetsCompat.Type.ime())
    }
}

/**
 * 依靠 View windowToken 收起 IME [原 closeDecor]
 * 注意：
 * 1) 依赖 view 已经 attach 到窗口，windowToken 有效；已脱离窗口时无效
 * 2) 内部获取系统服务使用 View 自身 context
 * 3) Android B（API 36）及以上：HIDE_IMPLICIT_ONLY / HIDE_NOT_ALWAYS 不再生效，统一按 0 处理
 * @param flags
 *  (1) InputMethodManager.HIDE_IMPLICIT_ONLY（值 0x0001）
 *   只在输入法是隐式唤起（非用户主动点输入框调出）的时候才收键盘。
 *   如果是用户主动点击输入框弹出来的，带这个 flag 调用 hideSoftInputFromWindow 不会收起
 *  (2) InputMethodManager.HIDE_NOT_ALWAYS（值 0x0002）
 *   正常情况下可以收起键盘；但如果这个输入法当初是用 SHOW_FORCED 强制唤起的，那就不收
 *   不是区分 “用户点的”，官方原文：除非当初是以 SHOW_FORCED 方式显示，否则隐藏
 */
fun View?.hideSoftInputFromWindow(flags: Int = 0) {
    if (this == null) return
    doOnAttach {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) 0 else flags)
    }
}

/**
 * 新版兼容收起软键盘：WindowInsetsControllerCompat
 */
fun View?.hideSoftInputCompat(window: Window) {
    this ?: return
    doOnAttach {
        val controller = WindowCompat.getInsetsController(window, this)
        controller.hide(WindowInsetsCompat.Type.ime())
    }
}

/**
 * 封装原生 InputMethodManager.toggleSoftInput
 * 注意：
 * 1) 依赖 IMM 内部维护的状态机，存在状态不同步风险，不保证结果符合预期
 * 2) showFlags：系统判定弹出时使用标记；hideFlags：系统判定收起时使用标记
 * 3) Android B（API 36）及以上，flag 不再生效，统一传 0
 * 4) 新业务优先使用 toggleSoftInputCompat
 */
fun View?.toggleSoftInput(showFlags: Int = 0, hideFlags: Int = 0) {
    this ?: return
    doOnAttach {
        val relShowFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) 0 else showFlags
        val relHideFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) 0 else hideFlags
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.toggleSoftInput(relShowFlags, relHideFlags)
    }
}

/**
 * 可控版切换软键盘：自己判断 IME 可见性，单向调用 show / hide
 * 替代原生 toggleSoftInput，消除原生状态不确定的坑
 * 注意：
 * 1) 依赖 View 已经 attached、rootWindowInsets 可用；未就绪时会默认尝试弹出
 * 2) 拿到的是布局完成后的状态，无法识别动画进行中的中间状态
 * 3) 想要稳定弹出，调用前最好保证 View 已经拿到焦点
 */
fun View?.toggleSoftInputCompat(window: Window) {
    this ?: return
    doOnAttach {
        val insets = ViewCompat.getRootWindowInsets(this)
        val imeVisible = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (imeVisible) {
            hideSoftInputCompat(window)
        } else {
            showSoftInputCompat(window)
        }
    }
}

/**
 * 震动
 */
@SuppressLint("MissingPermission")
fun View?.vibrate(milliseconds: Long) {
    if (this == null) return
    val vibrator = context?.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        vibrator?.vibrate(milliseconds)
    } else {
        vibrator?.vibrate(VibrationEffect.createOneShot(milliseconds, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

/**
 * 透明度
 * @param fromAlpha 0f-1f
 * @param toAlpha 0f-1f
 */
fun View?.alpha(fromAlpha: Float, toAlpha: Float, timeMS: Long, block: () -> Unit = {}) {
    if (this == null) return
    cancelAnim()
    val anim = AlphaAnimation(fromAlpha, toAlpha)
    // 最终是不透明的,执行前保证显示
    if (toAlpha == 1f) visible()
    anim.fillAfter = false
    anim.duration = timeMS
    anim.interpolator = AccelerateInterpolator()
    anim.doOnEnd {
        if (toAlpha == 0f) {
            gone()
        } else {
            visible()
        }
        block.invoke()
    }
    startAnimation(anim)
}

/**
 * 动画隐藏 (动画完成后透明度回滚显示)
 */
fun View?.fade(timeMS: Long = 500L, cancelAnim: Boolean = true, block: () -> Unit = {}) {
    if (this == null) return
    if (!isVisible) return
    if (timeMS <= 0) {
        gone()
        return
    }
    if (cancelAnim) {
        cancelAnim()
    } else if (animation != null) {
        if (animation.hasStarted() && !animation.hasEnded()) {
            return
        }
    }
    val anim = AlphaAnimation(1f, 0f)
    // 设置保持动画最后的状态 (回滚1f不做透明)
    anim.fillAfter = false
    // 设置动画时间
    anim.duration = timeMS
    // 设置插入器
    anim.interpolator = AccelerateInterpolator()
    // 设置监听
    anim.doOnEnd {
        gone()
        block.invoke()
    }
    startAnimation(anim)
}

/**
 * 动画显示
 */
fun View?.appear(timeMS: Long = 500L, cancelAnim: Boolean = true, block: () -> Unit = {}) {
    if (this == null) return
    if (isVisible) return
    if (timeMS <= 0) {
        visible()
        return
    }
    if (cancelAnim) {
        cancelAnim()
    } else if (animation != null) {
        if (animation.hasStarted() && !animation.hasEnded()) {
            return
        }
    }
    visible()
    val anim = AlphaAnimation(0f, 1f)
    anim.fillAfter = false
    anim.duration = timeMS
    anim.interpolator = AccelerateInterpolator()
    anim.doOnEnd {
        visible()
        block.invoke()
    }
    startAnimation(anim)
}

/**
 * 旋轉
 */
fun View?.rotate(timeMS: Long = 500L, cancelAnim: Boolean = true, block: () -> Unit = {}) {
    if (this == null) return
    if (cancelAnim) {
        cancelAnim()
    } else if (animation != null) {
        if (animation.hasStarted() && !animation.hasEnded()) {
            return
        }
    }
    val anim = AnimatorSet()
    anim.playTogether(ObjectAnimator.ofFloat(this, "rotation", 0f, 360f))
    anim.duration = timeMS
    anim.doOnEnd {
        // 重置为真实初始值，保持与 alpha 系列一致的状态干净原则
        this@rotate.rotation = 0f
        block.invoke()
    }
    anim.start()
}

/**
 * 展开页面按钮的动画，传入是否是展开状态
 */
fun View?.rotate(defaultState: Boolean = true): Boolean {
    if (this == null) return false
    if (animation != null) {
        if (animation.hasStarted() && !animation.hasEnded()) return false
    }
    val currentRotated = tag as? Boolean ?: defaultState
    val startDegree = if (currentRotated) 180f else 0f
    val endDegree = if (currentRotated) 0f else 180f
    tag = !currentRotated
    val anim = AnimatorSet()
    anim.playTogether(ObjectAnimator.ofFloat(this, "rotation", startDegree, endDegree))
    anim.duration = 500
    anim.start()
    return currentRotated
}

/**
 * 旋转
 */
fun View?.rotate(from: Float, to: Float, timeMS: Long, interpolator: Interpolator = AccelerateDecelerateInterpolator(), repeat: Boolean = false) {
    this ?: return
    animation?.cancel()
    val anim = RotateAnimation(from, to, Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f)
    anim.fillAfter = true
    anim.duration = timeMS
    if (repeat) anim.repeatCount = -1
    anim.interpolator = interpolator
    startAnimation(anim)
}

/**
 * 移动
 * @param type Animation.ABSOLUTE, Animation.RELATIVE_TO_SELF, or Animation.RELATIVE_TO_PARENT.
 */
fun View?.move(xFrom: Float, xTo: Float, yFrom: Float, yTo: Float, timeMS: Long, fillAfter: Boolean = true, onStart: (() -> Unit)? = null, onEnd: (() -> Unit)? = null, type: Int = Animation.RELATIVE_TO_SELF, interpolator: Interpolator = LinearInterpolator()) {
    this ?: return
    animation?.setAnimationListener(null)
    animation?.cancel()
    val anim = TranslateAnimation(type, xFrom, type, xTo, type, yFrom, type, yTo)
    if (fillAfter) anim.fillAfter = true
    anim.duration = timeMS
    anim.interpolator = interpolator
    anim.addListener(onEnd = {
        onEnd?.invoke()
    }, onStart = {
        onStart?.invoke()
    })
    startAnimation(anim)
}

/**
 * View 动画属性常量，避免魔法字符串
 */
object ViewAnimProps {
    //  平移 - 沿 X 轴水平移动（不影响布局位置，仅改变视觉渲染位置）
    const val TRANSLATION_X = "translationX"
    // 平移 - 沿 Y 轴垂直移动（不影响布局位置，仅改变视觉渲染位置）
    const val TRANSLATION_Y = "translationY"
    // 透明度 - 0f(完全透明) ~ 1f(完全不透明)
    const val ALPHA = "alpha"
    // 缩放 - 沿 X 轴水平缩放，1f 为原始大小
    const val SCALE_X = "scaleX"
    // 缩放 - 沿 Y 轴垂直缩放，1f 为原始大小
    const val SCALE_Y = "scaleY"
    // 旋转 - 绕 Z 轴在屏幕平面内旋转（2D 旋转），单位为度
    const val ROTATION = "rotation"
    // 旋转 - 绕 X 轴旋转（3D 翻转效果，类似卡片上下翻面），单位为度
    const val ROTATION_X = "rotationX"
    // 旋转 - 绕 Y 轴旋转（3D 翻转效果，类似卡片左右翻面），单位为度
    const val ROTATION_Y = "rotationY"
    // 绝对定位 - View 左边缘相对于父容器的 X 坐标（= left + translationX）
    const val X = "x"
    // 绝对定位 - View 上边缘相对于父容器的 Y 坐标（= top + translationY）
    const val Y = "y"
}

/**
 * 统一的 ObjectAnimator 创建入口
 * 1) 自动处理 null safety
 * 2) 属性名通过 ViewAnimProps 约束，IDE 可补全
 */
fun View?.animOfFloat(property: String, vararg values: Float): ObjectAnimator? {
    this ?: return null
    return ObjectAnimator.ofFloat(this, property, *values)
}

/**
 * 动画循环
 */
fun View?.loopAnim(@AnimRes animRes: Int) {
    this ?: return
    val anim = AnimationUtils.loadAnimation(context, animRes)
    loopAnim(anim)
}

fun View?.loopAnim(anim: Animation) {
    this ?: return
    cancelAnim()
    anim.apply {
        repeatMode = Animation.RESTART
        repeatCount = Animation.INFINITE
    }
    startAnimation(anim)
}

/**
 * 启动 XML 定义的动画
 * 1) 自动清理旧动画并触发其业务收尾
 * 2) 避免直接 startAnimation 导致的引用叠加
 */
fun View?.startAnim(@AnimRes animRes: Int) {
    this ?: return
    val anim = AnimationUtils.loadAnimation(context, animRes)
    startAnim(anim)
}

fun View?.startAnim(anim: Animation) {
    this ?: return
    cancelAnim()
    startAnimation(anim)
}

/**
 * 取消 View 的动画
 */
fun View?.cancelAnim() {
    this ?: return
    // 先停止播放，阻止后续帧计算
    animation?.cancel()
    // 再解绑，清理引用
    animation?.setAnimationListener(null)
    // 移除 View 对 Animation 的强引用
    clearAnimation()
    // ViewPropertyAnimator 清理
    animate()?.apply {
        cancel()
        setUpdateListener(null)
        setListener(null)
    }
}

/**
 * 开启硬件加速 (用显存换帧率，只有当“不换显存就会掉帧”时才值得开)
 * 1) 空 Paint 在渲染结果上与 null 一致，但在性能开销上不等价
 * 2) 硬件层的 Paint 仅支持以下三类属性，传其他任何属性都会被静默忽略或导致回退软件渲染：
 * ColorFilter	   整体调色、暗黑模式适配、灰度化	 Shader（BitmapShader/GradientShader等）
 * MaskFilter	   边缘模糊、浮雕效果	         PathEffect（DashPathEffect等）
 * Xfermode	       混合模式裁剪、圆角遮罩         StrokeCap / StrokeJoin / Style
 * Alpha (0-255)   整层透明度	                 TextSize / Typeface / FontFeatureSettings
 *
 * // 场景1：View 整体灰度化（如未选中状态）
 * val grayPaint = Paint().apply {
 *     colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
 * }
 * view.byHardwareAccelerate(grayPaint)
 *
 * // 场景2：View 整体暗化（如弹窗背景蒙层）
 * val dimPaint = Paint().apply {
 *     colorFilter = LightingColorFilter(0x888888, 0x000000)
 * }
 * view.byHardwareAccelerate(dimPaint)
 *
 * // 场景3：混合模式裁剪（如异形遮罩）
 * val maskPaint = Paint().apply {
 *     xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
 * }
 * view.byHardwareAccelerate(maskPaint)
 */
fun View?.byHardwareAccelerate(paint: Paint? = null) {
    if (this == null) return
    setLayerType(View.LAYER_TYPE_HARDWARE, paint)
}

/**
 * 关闭硬件加速
 */
fun View?.stopHardwareAccelerate() {
    if (this == null) return
    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
}

/**
 * 控件获取焦点
 */
fun View?.focus() {
    if (this == null) return
    // 设置输入框可聚集
    isFocusable = true
    // 设置触摸聚焦
    isFocusableInTouchMode = true
    // 请求焦点
    requestFocus()
    // 获取焦点
    findFocus()
}

/**
 * 获取View的文本内容并进行自定义trim处理
 * @param trimPredicate 自定义trim规则，默认移除所有Unicode空白字符
 * @param defaultValue 当View为空或文本为空时的默认值
 * @return 处理后的文本内容
 *
 * // 获取EditText文本，默认空字符串
 * val text = editText.text()
 * // 自定义trim规则，保留换行符
 * val customTrimmed = textView.text { !it.isWhitespace() || it == '\n' }
 * // 设置默认值
 * val safeText = nullableTextView.text(defaultValue = "N/A")
 */
fun View?.text(trimPredicate: (Char) -> Boolean = { it.isWhitespace() }, defaultValue: String = ""): String {
    return when (this) {
        null -> defaultValue
        is TextView -> text.toString().trim(trimPredicate).ifEmpty { defaultValue }
        else -> defaultValue
    }
}

/**
 * 反射获取 View 的 OnClickListener
 */
@SuppressLint("PrivateApi")
fun View?.clickListener(): View.OnClickListener? {
    return try {
        val listenerInfoField = View::class.java.getDeclaredField("mListenerInfo")
        listenerInfoField.isAccessible = true
        val listenerInfo = listenerInfoField.get(this)
        val onClickField = listenerInfo.javaClass.getDeclaredField("mOnClickListener")
        onClickField.isAccessible = true
        onClickField.get(listenerInfo) as? View.OnClickListener
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/**
 * 反射获取 View 的 OnLongClickListener
 */
@SuppressLint("PrivateApi")
fun View?.longClickListener(): View.OnLongClickListener? {
    return try {
        val listenerInfoField = View::class.java.getDeclaredField("mListenerInfo")
        listenerInfoField.isAccessible = true
        val listenerInfo = listenerInfoField.get(this)
        val longClickField = listenerInfo.javaClass.getDeclaredField("mOnLongClickListener")
        longClickField.isAccessible = true
        longClickField.get(listenerInfo) as? View.OnLongClickListener
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/**
 * 模拟手指离开，下发 ACTION_CANCEL 手势事件 (用于中断正在进行的触摸、拖拽、滚动手势，清除手势状态残留)
 * 适用场景：header下拉拖拽、列表滑动时，直接给当前正在接收触摸的目标 View 调用
 * 注意：事件不会自动向下分发，必须发给真正消费 touch 的 View，不要传给父容器
 */
fun ViewGroup?.actionCancel() {
    if (this == null) return
    // 构造 ACTION_CANCEL 事件（必须回收，避免内存泄漏）
    val cancelEvent = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
    // 分发取消事件（加try-catch避免极端场景崩溃）
    try {
        dispatchTouchEvent(cancelEvent)
    } catch (e: Exception) {
        e.printStackTrace()
    } finally {
        // 无论是否异常，都回收事件
        cancelEvent.recycle()
    }
//    // 清空 ItemTouchHelper 的选中状态（兜底）
//    (itemTouchHelper as? YourItemTouchHelper)?.select(null, YourItemTouchHelper.ACTION_STATE_IDLE)
}

/**
 * 遍历父布局的 child，批量隐藏或显示
 */
fun ViewGroup?.foreachChild(loop: (View) -> Unit) {
    if (this == null) return
    for (i in 0 until childCount) {
        loop(getChildAt(i))
    }
}

/**
 * 不存在才添加，避免同一个 View 重复 add 抛异常
 */
fun ViewGroup?.addChildIfNotExist(child: View?) {
    if (this == null) return
    child ?: return
    if (child.parent == null) {
        addView(child)
    }
}

/**
 * 安全移除子 View，仅当 child 不为空、且当前 ViewGroup 就是它的父容器时才移除
 */
fun ViewGroup?.removeChildIfExist(child: View?) {
    if (this == null) return
    child ?: return
    if (child.parent === this) {
        removeView(child)
    }
}

/**
 * 获取 resources 中的 color
 */
fun ViewGroup.color(@ColorRes res: Int): Int {
    return context.color(res)
}

/**
 * 获取 resources 中的 drawable
 */
fun ViewGroup.drawable(@DrawableRes res: Int, isMutate: Boolean = true): Drawable? {
    return context.drawable(res, isMutate)
}

/**
 * 获取 Resources 中的 font
 */
fun ViewGroup.font(@FontRes res: Int): Typeface? {
    return context.font(res)
}

/**
 * 获取 Resources 中的 Dimes
 */
fun ViewGroup.dimen(@DimenRes res: Int): Float {
    return context.dimen(res)
}

/**
 * 获取 Resources 中的 String
 */
fun ViewGroup.string(@StringRes res: Int, vararg param: Int): String {
    return context.string(res, *param)
}

fun ViewGroup.string(@StringRes res: Int, vararg param: String): String {
    return context.string(res, *param)
}

fun ViewGroup.string(@StringRes res: Int): String {
    return context.string(res)
}

/**
 * 传入上下文获取绘制的 item
 * 如果是 context 调用 inflate，因为并未插入父布局，所以 layoutParams 是获取不到的，会造成宽高绘制不正常
 * 故而使用父布局的 inflate 可以确保获取到准确的 layoutParams
 *  fun addToParent(parent: ViewGroup) {
 *    val view = getView()
 *    parent.addView(view)
 *    view.size(MATCH_PARENT, WRAP_CONTENT)
 *  }
 */
fun ViewGroup.inflate(@LayoutRes res: Int, attachToRoot: Boolean = false): View {
    return context.inflate(res, this, attachToRoot)
}

/**
 * 防止多次点击, 至少要 500 毫秒的间隔
 */
abstract class OnMultiClickListener(private val timeMS: Long = 500L, val click: (v: View) -> Unit = {}) : View.OnClickListener {
    private var lastClickTime: Long = 0L

    open fun onMultiClick(v: View) {
        click(v)
    }

    @Deprecated("请勿覆写此方法")
    override fun onClick(v: View) {
        val currentTimeNano = System.nanoTime() / 1000000L
        // 超过点击间隔后再将lastClickTime重置为当前点击时间
        if (currentTimeNano - lastClickTime >= timeMS) {
            lastClickTime = currentTimeNano
            onMultiClick(v)
        }
    }
}

/**
 * 设置覆盖色
 */
fun ImageView?.tint(@ColorRes res: Int) {
    this ?: return
    setColorFilter(context.color(res))
}

/**
 * 如果一个图片是在 LayerDrawable 内部的,通过代码设置该图片大小为 xml 内的设定大小,并返回该图片上下左右边距
 */
fun ImageView?.adjustLayerDrawable(@DrawableRes res: Int, targetItemIndex: Int) {
    this ?: return
    val layerDrawable = context.getTypedDrawable<LayerDrawable>(res) ?: return
    val bitmapDrawable = layerDrawable.getDrawable(targetItemIndex) as? BitmapDrawable
    // 提取目标图层的原始尺寸
    val xmlWidthPx = bitmapDrawable?.intrinsicWidth.orZero
    val xmlHeightPx = bitmapDrawable?.intrinsicHeight.orZero
    size(xmlWidthPx, xmlHeightPx)
    // 提取目标图层的 inset 作为外边距
    val marginStart = layerDrawable.getLayerInsetStart(targetItemIndex)
    val marginTop = layerDrawable.getLayerInsetTop(targetItemIndex)
    val marginEnd = layerDrawable.getLayerInsetEnd(targetItemIndex)
    val marginBottom = layerDrawable.getLayerInsetBottom(targetItemIndex)
    margin(marginStart, marginTop, marginEnd, marginBottom)
}

/**
 * 图片 src 资源
 * setImageResource() 里面是 int 类型 无法使用 setImageResource 来清空图片,不过 Bitmap 可以设置为 null 从而达到设置为空的效果 -> 设置 setImageDrawable(null)
 */
fun ImageView?.setDrawable(drawable: Drawable?) {
    this ?: return
    setImageDrawable(drawable)
}

/**
 * 1) 调用 setImageResource(0) 会导致 ImageView 显示一个默认的占位符图片，而不是显示任何有效的图像资源‌
 * 2) 调用 setImageResource(-1) 会闪退报错
 * 3) 清空 ImageView 资源统一调用 setDrawable(null)
 */
@SuppressLint("ResourceType")
fun ImageView?.setResource(@DrawableRes resId: Int) {
    this ?: return
    // 负数直接拦截，避免Resources NotFound崩溃
    if (resId < 0) return
    setImageResource(resId)
}

/**
 * 清除背景
 */
fun ImageView?.clearImage() {
    this ?: return
    setImageDrawable(null)
}

/**
 * 根据密码是否可见，切换对应的图标资源
 * @param isVisible 密码当前是否可见
 * @param visibleRes 密码可见时的图标（如：睁眼）
 * @param hiddenRes 密码不可见时的图标（如：闭眼）
 */
fun ImageView?.updatePasswordIcon(isVisible: Boolean, @DrawableRes visibleRes: Int, @DrawableRes hiddenRes: Int) {
    this ?: return
    setImageResource(if (isVisible) visibleRes else hiddenRes)
}

/**
 * 用于存储每个 ImageView 的订阅状态
 * 只要ImageView 被销毁 / 页面被销毁 / 没有任何地方强引用它 那么 GC 一来，WeakHashMap 就会把这条记录自动删掉
 */
private val subscriptionMap by lazy { WeakHashMap<ImageView, AtomicBoolean>() }

/**
 * 设置一个新的 Bitmap
 */
fun ImageView?.setBitmap(observer: LifecycleOwner?, bit: Bitmap?) {
    if (this == null || bit == null) return
    // 主动清理一次无效条目（GC 未及时回收的 / 实时干净，无残留）
    subscriptionMap.entries.removeAll { !it.key.isAttachedToWindow }
    // 优先使用传入的 observer，否则自动获取当前 View 所在的 LifecycleOwner
    val targetObserver = observer ?: getLifecycleOwner()
    // 检查 Lifecycle 是否已销毁（避免给销毁的页面设置 Bitmap）
    if (targetObserver?.lifecycle?.currentState == Lifecycle.State.DESTROYED) {
        // 直接回收新 Bitmap，不设置
        if (!bit.isRecycled) {
            bit.recycle()
        }
        return
    }
    // 获取当前显示的 Bitmap（可能为 null）
    val currentBitmap = (this.drawable as? BitmapDrawable)?.bitmap
    // 只有当新旧 Bitmap 不是同一个对象时，才回收旧图
    if (currentBitmap !== bit) {
        safeRecycle()
    }
    // 检查是否已经订阅过
    val isSubscribed = subscriptionMap.getOrPut(this) { AtomicBoolean(false) }
    if (!isSubscribed.getAndSet(true)) {
        targetObserver.doOnDestroy {
            safeRecycle()
            // 解除引用
            setImageDrawable(null)
            // 移除订阅状态标记
            subscriptionMap.remove(this)
        }
    }
    // 设置新 Bitmap -> 等价于 setImageDrawable(BitmapDrawable(resources, bitmap))
    setImageBitmap(bit)
}

/**
 * ImageView 回收
 */
fun ImageView?.safeRecycle() {
    this ?: return
    val mDrawable = this.drawable
    if (mDrawable is BitmapDrawable) {
        val bitmap = mDrawable.bitmap
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

/**
 * 可折叠 list 初始化
 */
fun ExpandableListView?.init(adapter: BaseExpandableListAdapter) {
    this ?: return
    // 去除右侧箭头
    setGroupIndicator(null)
    // 使列表不能点击收缩
    setOnGroupClickListener { _, _, _, _ -> true }
    // 设置折叠适配器
    setAdapter(adapter)
}

/**
 * 无阴影的 CardView
 */
fun CardView?.init(cornerRadius: Float = 0f) {
    this ?: return
    // 阴影高度设为0
    cardElevation = 0f
    // 最大阴影高度设为0
    maxCardElevation = 0f
    // 兼容低版本的阴影属性
    elevation = 0f
    // 圆角半径（按需调整）
    radius = cornerRadius
    // 防止图片溢出圆角
    preventCornerOverlap = true
    // 无阴影时可关闭兼容padding
    useCompatPadding = false
    // 透明背景
    setCardBackgroundColor(resources.getColor(android.R.color.transparent, context.theme))
}

/**
 * 给 NestedScrollView 添加滚动透明度监听
 * 滚动距离在 0 ~ menuHeight 之间时，alpha 从 0 平滑过渡到 1
 * 滚动超过 menuHeight，alpha 固定为 1
 * @param menuHeight 透明度渐变的总高度（阈值） -> 对应控件的高度
 * @param func 透明度回调
 */
fun NestedScrollView?.addAlphaListener(menuHeight: Int, func: (alpha: Float) -> Unit?) {
    // 空安全：如果 NestedScrollView 为 null，直接返回
    this ?: return
    // 设置滚动监听
    setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
        // 防御性判断：防止高度为 0 导致除零异常
        if (menuHeight <= 0) {
            func(0f)
            return@OnScrollChangeListener
        }
        // 滚动距离 / 渐变高度 → 得到 0~1 的透明度
        val alpha = (scrollY.toFloat() / menuHeight).coerceIn(0f, 1f)
        // 把计算好的透明度回调出去
        func(alpha)
    })
}

/**
 * 切换抽屉开关状态 (覆盖在界面上)
 * 篩選欄的操作/禁止右侧主动滑出
 * setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
 */
fun DrawerLayout?.toggleDrawer(gravity: Int = GravityCompat.START): Boolean {
    this ?: return false
    if (isDrawerOpen(gravity)) {
        closeDrawer(gravity)
    } else {
        openDrawer(gravity)
    }
    return true
}

/**
 * 抽屉是否打开
 */
fun DrawerLayout?.isDrawerOpened(gravity: Int = GravityCompat.START): Boolean {
    this ?: return false
    return isDrawerOpen(gravity)
}

/**
 * 按下返回键时处理抽屉逻辑
 * @param gravity 抽屉方向
 * @return true:已处理拦截返回键 false:未处理交给系统
 */
fun DrawerLayout?.handleBackPressed(gravity: Int = GravityCompat.START): Boolean {
    this ?: return false
    if (isDrawerOpened(gravity)) {
        closeDrawer(gravity)
        return true
    }
    return false
}

/**
 * AppBarLayout 垂直滑动距离监听
 */
fun AppBarLayout?.setOnOffsetChangedListener(owner: LifecycleOwner? = getLifecycleOwner(), func: (verticalOffset: Int) -> Unit = {}) {
    this ?: return
    val listener = AppBarLayout.OnOffsetChangedListener { _, verticalOffset ->
        func.invoke(verticalOffset)
    }
    addOnOffsetChangedListener(listener)
    owner.doOnDestroy {
        removeOnOffsetChangedListener(listener)
    }
}

/**
 * AppBarLayout 状态监听
 * @Volatile
 * private var appBarState = AppBarLayoutStateChangeListener.State.EXPANDED
 * mBinding?.alHeader.stateChanged {
 *    appBarState = it
 * }
 * // 获取一下当前列表处于什么状态
 * when (appBarState) {
 *     // 折叠状态 -> 根据底部列表值做特殊处理
 *     AppBarLayoutStateChangeListener.State.COLLAPSED -> {
 *         // 当列表为空（adapter.size ≤ 0）时，开启嵌套滚动（让用户滑动空白区域也能触发 AppBar 折叠 / 展开）
 *         val childCount = mBinding?.adapter?.size().orZero
 *         if (childCount <= 0) {
 *             mBinding?.xrvList?.isNestedScrollingEnabled = true
 *             mBinding?.xrvList?.refresh.disable()
 *             mBinding?.refresh.enable()
 *         } else {
 *             mBinding?.xrvList?.isNestedScrollingEnabled = false
 *             mBinding?.xrvList?.refresh.enable()
 *             mBinding?.refresh.disable()
 *         }
 *     }
 */
fun AppBarLayout?.setOnStateChangedListener(owner: LifecycleOwner? = getLifecycleOwner(), func: (state: AppBarLayoutStateChangeListener.State) -> Unit = {}) {
    this ?: return
    val listener = object : AppBarLayoutStateChangeListener() {
        override fun onStateChanged(appBarLayout: AppBarLayout?, state: State) {
            func.invoke(state)
        }
    }
    addOnOffsetChangedListener(listener)
    owner.doOnDestroy {
        removeOnOffsetChangedListener(listener)
    }
}

/**
 * AppBarLayout 是否显示折叠的监听,捕获其状态(系统并未提供)
 */
abstract class AppBarLayoutStateChangeListener : AppBarLayout.OnOffsetChangedListener {
    // 默认状态 -> 展开
    private var mCurrentState = State.EXPANDED

    // 默认配置 (静态)
    companion object {
        // 基础像素容差（兜底最小值）
        private const val BASE_TOLERANCE_PX = 5
        // 动态容差比例（总滚动范围的5%，适配不同高度的AppBar）
        private const val DYNAMIC_TOLERANCE_RATIO = 0.05f
        // 状态锁定阈值：折叠/展开状态下，偏移变化小于该值不切换状态（防止抖动）
        private const val STATE_LOCK_THRESHOLD = 0.02f
    }

    // 状态枚举类
    enum class State {
        // 展开，折叠，中间
        EXPANDED, COLLAPSED, IDLE
    }

    override fun onOffsetChanged(appBarLayout: AppBarLayout?, verticalOffset: Int) {
        // 布局未完成直接返回
        val totalScrollRange = appBarLayout?.totalScrollRange ?: 0
        // 判空避免后续计算出错
        if (totalScrollRange == 0) return
        // 动态容差：总滚动范围的5%（比如总高度1000px，容差50px）
        val dynamicTolerance = (totalScrollRange * DYNAMIC_TOLERANCE_RATIO).toInt()
        // 最终容差：取动态容差和基础像素容差的最大值（保底）
        val finalTolerance = maxOf(BASE_TOLERANCE_PX, dynamicTolerance)
        // 计算当前偏移占总范围的比例（0=展开，1=折叠）
        val offsetRatio = abs(verticalOffset).toFloat() / totalScrollRange
        // 折叠/展开状态下，偏移比例变化小于2% → 不切换状态（锁定）
        val isStateLocked = when (mCurrentState) {
            State.EXPANDED -> offsetRatio < STATE_LOCK_THRESHOLD
            State.COLLAPSED -> (1 - offsetRatio) < STATE_LOCK_THRESHOLD
            // 中间状态不锁定
            State.IDLE -> false
        }
        // 锁定状态下，直接忽略本次偏移
        if (isStateLocked) return
        val newState = when {
            // 展开判断：偏移量 ≤ 最终容差（基础+动态双保底）
            abs(verticalOffset) <= finalTolerance -> State.EXPANDED
            // 折叠判断：偏移量 ≥ 总范围 - 最终容差（双重保底，避免漏判）
            abs(verticalOffset) >= (totalScrollRange - finalTolerance) -> State.COLLAPSED
            // 中间状态
            else -> State.IDLE
        }
        // 只有状态真正变化时才回调（避免重复）
        if (newState != mCurrentState) {
            mCurrentState = newState
            onStateChanged(appBarLayout, newState)
        }
    }

    abstract fun onStateChanged(appBarLayout: AppBarLayout?, state: State)

}

/**
 * 假设你有一个 TextView 的 ID 为 R.id.textView，需要设置：
 * start_toStartOf="parent"
 * end_toEndOf="parent"
 * top_toTopOf="parent"
 * // 创建 ConstraintSet 对象
 * val constraintSet = ConstraintSet()
 * // 克隆当前布局的约束
 * constraintSet.clone(mBinding?.clRoot)
 * constraintSet.apply {
 *     textViewId.startToStartOf() // 默认目标为父布局
 *     textViewId.endToEndOf()
 *     textViewId.topToTopOf()
 *     // 如需指定非父布局的目标视图，传入目标 ID 即可：
 *     // textViewId.startToStartOf(targetId = R.id.anotherView)
 * }
 * constraintSet.applyTo(mBinding?.clRoot)
 */
fun ConstraintLayout?.applyConstraints(block: ConstraintSet.() -> Unit) {
    this ?: return
    val constraintSet = ConstraintSet()
    constraintSet.clone(this)
    constraintSet.block()
    constraintSet.applyTo(this)
}

fun ConstraintSet.startToStartOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "startToStartOf")) return
    connect(viewId, ConstraintSet.START, targetId, ConstraintSet.START, margin)
}

fun ConstraintSet.startToEndOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "startToEndOf")) return
    connect(viewId, ConstraintSet.START, targetId, ConstraintSet.END, margin)
}

fun ConstraintSet.endToEndOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "endToEndOf")) return
    connect(viewId, ConstraintSet.END, targetId, ConstraintSet.END, margin)
}

fun ConstraintSet.endToStartOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "endToStartOf")) return
    connect(viewId, ConstraintSet.END, targetId, ConstraintSet.START, margin)
}

fun ConstraintSet.topToTopOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "topToTopOf")) return
    connect(viewId, ConstraintSet.TOP, targetId, ConstraintSet.TOP, margin)
}

fun ConstraintSet.topToBottomOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "topToBottomOf")) return
    connect(viewId, ConstraintSet.TOP, targetId, ConstraintSet.BOTTOM, margin)
}

fun ConstraintSet.bottomToBottomOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "bottomToBottomOf")) return
    connect(viewId, ConstraintSet.BOTTOM, targetId, ConstraintSet.BOTTOM, margin)
}

fun ConstraintSet.bottomToTopOf(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID, margin: Int = 0) {
    if (!isValidIds(viewId, targetId, "bottomToTopOf")) return
    connect(viewId, ConstraintSet.BOTTOM, targetId, ConstraintSet.TOP, margin)
}

fun ConstraintSet.center(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID) {
    if (!isValidIds(viewId, targetId, "center")) return
    startToStartOf(viewId, targetId)
    topToTopOf(viewId, targetId)
    endToEndOf(viewId, targetId)
    bottomToBottomOf(viewId, targetId)
}

fun ConstraintSet.centerHorizontally(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID) {
    if (!isValidIds(viewId, targetId, "centerHorizontally")) return
    startToStartOf(viewId, targetId)
    endToEndOf(viewId, targetId)
}

fun ConstraintSet.centerVertically(viewId: Int, targetId: Int = ConstraintSet.PARENT_ID) {
    if (!isValidIds(viewId, targetId, "centerVertically")) return
    topToTopOf(viewId, targetId)
    bottomToBottomOf(viewId, targetId)
}

// 封装检查 viewId 和 targetId 是否有效的函数
private fun isValidIds(viewId: Int, targetId: Int, methodName: String): Boolean {
    if (viewId == ConstraintSet.UNSET || targetId == ConstraintSet.UNSET) {
        "Invalid view ID provided for $methodName. viewId: $viewId, targetId: $targetId".logA()
        return false
    }
    return true
}