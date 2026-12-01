package com.example.mvvm.widget

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import kotlin.math.abs

/**
 * 可拖动浮标 View
 *  <com.example.mvvm.widget.FloatDragLayout
 *      android:id="@+id/floatView"
 *      android:layout_width="wrap_content"
 *      android:layout_height="wrap_content"
 *      android:layout_gravity="bottom|end"
 *      android:clipChildren="false">
 *      <!-- 你的浮标图片、关闭按钮等布局 -->
 *      <ImageView
 *          android:layout_width="60dp"
 *          android:layout_height="60dp"
 *          android:src="@drawable/ic_float"/>
 *  </com.example.mvvm.widget.FloatDragLayout>
 *
 * 使用示例:
 *  binding.floatView.onFloatClick = {
 *      // 跳转逻辑
 *  }
 *  // 关闭拖动
 *  binding.floatView.isDragEnable = false
 */
@SuppressLint("ClickableViewAccessibility")
class FloatDragLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) : FrameLayout(context, attrs, defStyleAttr) {
    private var lastRawX = 0
    private var lastRawY = 0
    private var startTransX = 0f
    private var startTransY = 0f
    private var baseTransX = 0f
    private var baseTransY = 0f
    private var hasRecordBasePos = false
    private var isDragging = false
    private var currentAdsorbAnim: ValueAnimator? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val interpolator = DecelerateInterpolator(1.2f)
    var isDragEnable = true // 是否开启拖动
    var enableAdsorb = true // 是否开启贴边吸附
    var onFloatClick: (() -> Unit)? = null

    companion object {
        private const val DEFAULT_ADSORB_THRESHOLD_PX = 80f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        currentAdsorbAnim?.cancel()
        currentAdsorbAnim = null
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!hasRecordBasePos) {
            baseTransX = translationX
            baseTransY = translationY
            hasRecordBasePos = true
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isDragEnable) {
            return super.onTouchEvent(event)
        }
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                currentAdsorbAnim?.cancel()
                lastRawX = event.rawX.toInt()
                lastRawY = event.rawY.toInt()
                startTransX = translationX
                startTransY = translationY
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX.toInt() - lastRawX
                val dy = event.rawY.toInt() - lastRawY
                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                }
                var newTransX = startTransX + dx
                val newTransY = startTransY + dy
                // ===== 边界钳位：禁止拖出父容器 =====
                val parentView = parent as? ViewGroup ?: return super.onTouchEvent(event)
                val pw = parentView.width.toFloat()
                val w = width.toFloat()
                // 可视左边界 translationX 下限
                val minTransX = -left.toFloat()
                // 可视右边界 translationX 上限
                val maxTransX = pw - w - left.toFloat()
                newTransX = newTransX.coerceIn(minTransX, maxTransX)
                translationX = newTransX
                translationY = newTransY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!isDragging && event.x >= 0 && event.x <= width && event.y >= 0 && event.y <= height) {
                    onFloatClick?.invoke()
                }
                if (enableAdsorb && isDragging) {
                    runAdsorbAnimation()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun runAdsorbAnimation() {
        currentAdsorbAnim?.cancel()
        val parentView = parent as? ViewGroup ?: return
        val parentWidth = parentView.width.toFloat()
        if (parentWidth <= 0f) return
        val w = width.toFloat()
        // 当前视觉左坐标 = left + translationX
        val visualLeft = left + translationX
        // 当前视觉右坐标 = left + translationX + w
        val visualRight = visualLeft + w
        val gapToRight = parentWidth - visualRight
        val targetTransX = when {
            // 靠近左边：距离左边界小于阈值 → 贴左
            visualLeft in 0f..DEFAULT_ADSORB_THRESHOLD_PX -> {
                // 贴左目标：visualLeft = 0 → left + transX = 0
                -left.toFloat()
            }
            // 靠近右边：距离右边界小于阈值 → 贴右（原有逻辑）
            gapToRight in 0f..DEFAULT_ADSORB_THRESHOLD_PX -> {
                parentWidth - w - left.toFloat()
            }
            // 中间区域，不吸附，直接返回
            else -> {
                return
            }
        }
        val anim = ValueAnimator.ofFloat(translationX, targetTransX)
        anim.duration = 220
        anim.interpolator = interpolator
        anim.addUpdateListener {
            translationX = it.animatedValue as Float
        }
        anim.doOnEnd {
            currentAdsorbAnim = null
        }
        anim.start()
        currentAdsorbAnim = anim
    }

    /**
     * 复位到 View 初始布局位置（XML 摆放的原始位置）
     */
    fun backToOrigin() {
        currentAdsorbAnim?.cancel()
        translationX = baseTransX
        translationY = baseTransY
    }

}