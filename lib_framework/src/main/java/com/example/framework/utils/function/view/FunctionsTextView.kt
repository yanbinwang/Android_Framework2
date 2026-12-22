package com.example.framework.utils.function.view

import android.app.Activity
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.HideReturnsTransformationMethod
import android.text.method.LinkMovementMethod
import android.text.method.PasswordTransformationMethod
import android.text.style.ClickableSpan
import android.util.TypedValue
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.annotation.FontRes
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import com.example.framework.utils.BlackListFilter
import com.example.framework.utils.CjkLetterDigitUnderlineFilter
import com.example.framework.utils.DecimalInputFilter
import com.example.framework.utils.NoEmojiFilter
import com.example.framework.utils.NumberLimitFilter
import com.example.framework.utils.SpaceInputFilter
import com.example.framework.utils.SpaceTextWatcher
import com.example.framework.utils.WhiteListFilter
import com.example.framework.utils.builder.TimerBuilder.Companion.schedule
import com.example.framework.utils.function.doOnDestroy
import com.example.framework.utils.function.font
import com.example.framework.utils.function.value.add
import com.example.framework.utils.function.value.divide
import com.example.framework.utils.function.value.multiply
import com.example.framework.utils.function.value.orFalse
import com.example.framework.utils.function.value.orZero
import com.example.framework.utils.function.value.parseColor
import com.example.framework.utils.function.value.subtract
import com.example.framework.utils.function.value.toArrayList
import java.lang.ref.WeakReference
import java.math.RoundingMode
import java.util.Random

//------------------------------------textview扩展函数类------------------------------------
/**
 * 直线渐变
 */
fun TextView?.linearGradient(startColor: String?, endColor: String?) {
    this ?: return
    paint.shader = LinearGradient(0f, 0f, paint.textSize * text.length, 0f, startColor.parseColor(), endColor.parseColor(), Shader.TileMode.CLAMP)
    invalidate()
}

/**
 * 下划线
 */
fun TextView?.underLine(haveLine: Boolean) {
    this ?: return
    paintFlags = if (haveLine) {
        paintFlags or Paint.UNDERLINE_TEXT_FLAG
    } else {
        paintFlags xor Paint.UNDERLINE_TEXT_FLAG
    }
}

/**
 * 加粗
 */
fun TextView?.bold(isBold: Boolean) {
    this ?: return
    typeface = if (isBold) {
        Typeface.defaultFromStyle(Typeface.BOLD)
    } else {
        Typeface.defaultFromStyle(Typeface.NORMAL)
    }
}

/**
 * 设置字体
 * setTypeface(自定义字体, BOLD)：保留你的字体，只加粗
 * defaultFromStyle(BOLD)：直接用系统默认字体
 * setTypeface(font(R.font.font_bold), Typeface.NORMAL)
 */
fun TextView?.font(@FontRes res: Int? = null, style: Int = Typeface.NORMAL) {
    this ?: return
    val tf = if (res == null) null else context.font(res)
    setTypeface(tf, style)
}

/**
 * 字重数值	对应名称（英文）	中文描述	      常见使用场景
 * 100	      Thin	         极细	     特殊设计感标题
 * 200	    Extra Light	     超轻	     轻量正文、辅助文字
 * 300	      Light	         轻量	      正文、注释
 * 400	     Regular	   常规（默认）    大多数正文内容
 * 500	     Medium	         中等	   强调性文字（比常规稍重）
 * 600	    Semi Bold	     半粗	   小标题、重点标签
 * 700	     Bold	         加粗（标准）	  标题、按钮文字
 * 800	   Extra Bold	     超粗	   大标题、强强调文字
 * 900	     Black	         特粗	     品牌名、醒目标题
 */
fun TextView?.fontWeight(weight: Int) {
    this ?: return
    val validWeight = weight.coerceIn(100, 900)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // 原生方法，直接设置字重
        setTypeface(Typeface.create(null as Typeface?, validWeight))
    } else {
        // 低版本（23-25）兼容逻辑
        when {
            validWeight >= 700 -> {
                // 模拟加粗（700-900）：启用 fakeBold，可适当增加描边
                paint.isFakeBoldText = true
                paint.style = Paint.Style.FILL_AND_STROKE
                // 基于文字大小动态调整
                paint.strokeWidth = textSize * 0.01f
            }
            validWeight <= 300 -> {
                // 模拟细体（100-300）：禁用 fakeBold，确保无描边
                paint.isFakeBoldText = false
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
            }
            else -> {
                // 常规/中等（400-600）：默认样式
                paint.isFakeBoldText = false
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
            }
        }
        invalidate()
    }
}

/**
 * 字体颜色
 */
fun TextView?.textColor(@ColorRes res: Int) {
    this ?: return
    this.setTextColor(ContextCompat.getColor(context, res))
}

/**
 * TextView 颜色随机
 */
fun TextView?.randomTextColor() {
    this ?: return
    val random = Random()
    val r = random.nextInt(256)
    val g = random.nextInt(256)
    val b = random.nextInt(256)
    setTextColor(Color.rgb(r, g, b))
}

/**
 * 通过 dimens.xml（pt/dp/sp 皆可，AutoSize 适配）中定义的资源 ID，给 TextView 设置文字大小，不管资源里写的是什么单位，最终都转成像素（PX）给 TextView 用
 *
 * setTextSize(TypedValue.COMPLEX_UNIT_PX, ...)：
 * 第一个参数 TypedValue.COMPLEX_UNIT_PX 明确告诉系统：“后面的数值单位是像素”。因此，TextView 会直接使用转换后的像素值设置文字大小
 *
 * context.resources.getDimension(res)：
 * 从资源中获取尺寸值，自动将资源中定义的单位（dimes用的 pt）转换为 PX（像素）
 * 举例：若 dimens.xml 中是 <dimen name="textSize12">12pt</dimen>，则 getDimension(..) 会根据当前设备的屏幕密度，把 12pt 转换为对应的像素值（比如在某设备上可能是 24px）
 *
 * 示例：
 * <dimen name="text_size_title">18pt</dimen>
 * titleView.textSize(R.dimen.text_size_title)
 */
fun TextView?.textSize(@DimenRes res: Int) {
    this ?: return
    this.setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(res))
}

/**
 * 项目 UI 还原专用，直接用 pt / dp 计算后的像素
 * 直接接收一个像素值（PX），并将其设置为 TextView 的文字大小
 * 使用扩展函数 12.pt 传入的话，会以设计图换算后的值为准设置给 TextView 用
 *
 * 示例：
 * // 设计稿中的 12dp，经过 AutoSize / 窗口宽度换算后得到 PX
 * titleView.pxTextSize(12.ptFloat)
 * // 也可以直接传入已经计算好的像素值
 * titleView.pxTextSize(36f)
 */
fun TextView?.pxTextSize(size: Float) {
    this ?: return
    this.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
}

/**
 * 系统标准 sp 字体（跟随系统设置）
 * 将 value 按 SP 单位，结合当前页面的屏幕参数，转换为 PX
 *
 * 示例：
 * // 按当前页面的屏幕参数，将 16sp 转换为 PX 后设置
 * titleView.spTextSize(16f)
 */
fun TextView?.spTextSize(value: Float) {
    this ?: return
    // 用当前上下文的 metrics 转换 SP 为 PX
    val pxValue = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, context.resources.displayMetrics)
    // 显式指定单位为 PX，避免二次转换
    this.setTextSize(TypedValue.COMPLEX_UNIT_PX, pxValue)
}

/**
 * 给 TextView 设置上下左右图片
 * drawables 集合内引用 drawable() 扩展函数，加了 mutate() 安全隔离
 */
fun TextView?.applyDrawable(drawables: Array<Drawable?>, drawablePadding: Int?, width: Int?, height: Int?, @ColorInt tintColor: Int?) {
    if (this == null || drawables.size != 4) return
    // 图片间距
    drawablePadding?.let {
        compoundDrawablePadding = it
    }
    // 图片大小
    val configAction = { drawable: Drawable? ->
        if (width != null && height != null) {
            drawable?.setBounds(0, 0, width, height)
        }
        if (tintColor != null) {
            drawable?.mutate()?.setTint(tintColor)
        }
    }
    val left = drawables[0]
    val top = drawables[1]
    val right = drawables[2]
    val bottom = drawables[3]
    configAction(left)
    configAction(top)
    configAction(right)
    configAction(bottom)
    setCompoundDrawables(left, top, right, bottom)
}

/**
 * 如果 TextView 文字带有链接跳转，直接使用此构造函数
 */
fun TextView?.applySpannable(spannable: Spannable) {
    this ?: return
    text = spannable
    // 仅按需启用 LinkMovementMethod
    val hasClickable = spannable.getSpans(0, spannable.length, ClickableSpan::class.java).isNotEmpty()
    movementMethod = if (hasClickable) LinkMovementMethod.getInstance() else null
    // 高亮色统一清除
    clearHighlightColor()
}

/**
 * 清除高亮
 */
fun TextView?.clearHighlightColor() {
    this ?: return
    highlightColor = Color.TRANSPARENT
}

/**
 * 设置撑满的文本内容
 */
fun TextView?.matchText() {
    this ?: return
    // 如果已经完成布局，直接处理文本,若未完成布局，监听布局变化，布局完成后处理文本
    doOnceAfterLayout {
        // 获取原始文本
        val rawText = text.toString()
        // 获取 TextView 的画笔，包含字体等信息
        val tvPaint = paint
        // 计算 TextView 可用于显示文本的宽度
        val tvWidth = width - paddingLeft - paddingRight
        // 移除原始文本中的 \r 并按 \n 分割成多行
        val rawTextLines = rawText.replace("\r", "").split('\n')
        // 用于存储处理后的文本
        val sbNewText = StringBuilder()
        // 重新生成字符串
        for (line in rawTextLines) {
            if (tvPaint.measureText(line) <= tvWidth) {
                // 若当前行宽度小于等于可用宽度，直接添加到结果中
                sbNewText.append(line)
            } else {
                // 若当前行宽度超过可用宽度，按字符拆分处理
                var currentLine = StringBuilder()
                var currentWidth = 0f
                for (char in line) {
                    val charWidth = tvPaint.measureText(char.toString())
                    if (currentWidth + charWidth <= tvWidth) {
                        // 若添加当前字符后宽度仍小于等于可用宽度，添加该字符
                        currentLine.append(char)
                        currentWidth += charWidth
                    } else {
                        // 若添加当前字符后宽度超过可用宽度，换行并重置当前行和宽度
                        sbNewText.append(currentLine).append('\n')
                        currentLine = StringBuilder().append(char)
                        currentWidth = charWidth
                    }
                }
                // 添加最后一行处理后的文本
                sbNewText.append(currentLine)
            }
            // 每行处理完后添加换行符
            sbNewText.append('\n')
        }
        // 移除末尾多余的换行符
        if (sbNewText.isNotEmpty() && sbNewText.last() == '\n') {
            sbNewText.deleteCharAt(sbNewText.length - 1)
        }
        // 更新 TextView 的文本
        text = sbNewText.toString()
    }
}

/**
 * 自动跑马灯滚动效果
 * 适用于：标题、超长文本、Toolbar 标题等
 */
fun TextView?.enableMarquee() {
    this ?: return
    // 必须单行
    isSingleLine = true
    // 跑马灯模式
    ellipsize = TextUtils.TruncateAt.MARQUEE
    // 无限循环
    marqueeRepeatLimit = -1
    // 强制获取焦点
    isFocusable = true
    isFocusableInTouchMode = true
    requestFocus()
    // 解决部分机型/布局中不滚动的问题（如被包裹在 Toolbar 里）
    isSelected = true
}

/**
 * 某些特殊布局如一个输入框最后测有个 TextView，然后输入框内容又是居中的
 * 通常外层会套一个 FrameLayout，然后把 TextView 绘制在右侧，但是边距显示会很不正常
 * 调用当前构造函数修整这种畸形效果,绘制时设置 EditText 宽度 match，TextView 居左右侧都可以
 */
fun TextView?.fixDistance(editText: EditText?) {
    if (this == null || editText == null) return
    doOnceAfterLayout {
        editText.margin(start = it.measuredWidth, end = it.measuredWidth)
    }
}

/**
 * 获取 TextView 文字占据的行数 (代码中在设置了 text 后调取 需要注意如果在 list 列表的话，数据不宜过多，会造成卡顿)
 * xml中设置属性：
 * android:ellipsize="end"
 * android:maxLines="2"
 */
inline fun TextView?.ellipsisCount(crossinline listener: (ellipsisCount: Int) -> Unit = {}) {
    if (this == null) {
        listener.invoke(0)
        return
    }
    // 若 TextView 已经完成布局，直接获取省略字符数量
    doOnceAfterLayout {
        /**
         * 当 TextView 刚绑定数据但尚未完成测量，或者文本被设置为空字符串时，lineCount 可能返回 0。
         * 此时 lineCount - 1 等于 -1，传入 layout?.getEllipsisCount(-1) 会直接抛出 ArrayIndexOutOfBoundsException。
         * 虽然外层有 layout? 的空安全保护，但 layout 不为 null 且 lineCount == 0 是真实存在的状态，空安全拦不住这个异常
         */
        val ellipsisCount = layout?.run {
            if (lineCount > 0) getEllipsisCount(lineCount - 1) else 0
        }.orZero
        listener.invoke(ellipsisCount)
    }
}

/**
 * 切换 EditText 密码可见状态：明文 ↔ 密文
 * @return true：切换为密文；false：切换为明文
 */
fun EditText?.togglePasswordVisible(): Boolean {
    this ?: return false
    var isCipher = false
    try {
        if (transformationMethod == HideReturnsTransformationMethod.getInstance()) {
            transformationMethod = PasswordTransformationMethod.getInstance()
            isCipher = false
        } else {
            transformationMethod = HideReturnsTransformationMethod.getInstance()
            isCipher = true
        }
        if (!text.isNullOrEmpty()) {
            setSelection(text.length)
        }
//        postInvalidate() // 子线程执行
        invalidate() // 主线程执行
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return isCipher
}

/**
 * 弹出软键盘并获取焦点
 * class InputDialog(activity: FragmentActivity) : BaseDialog<ViewDialogInputBinding>(activity, R.style.InputDialogStyle, MATCH_PARENT, 60, BOTTOM, false) {
 *   private var listener: ((text: String) -> Unit)? = null
 *
 *   init {
 *      setDialogCancelable(true)
 *      mBinding?.tvSend.click {
 *        submit()
 *      }
 *   }
 *
 *   fun showIme() {
 *      mBinding?.etContent.showIme()
 *   }
 *
 *   fun hideIme() {
 *      mBinding?.etContent.hideIme()
 *   }
 *
 *   fun submit() {
 *      listener?.invoke(content())
 *      mBinding?.etContent.clear()
 *      dismiss()
 *   }
 *
 *   fun content(): String {
 *      return mBinding?.etContent.text()
 *   }
 *
 *   fun setOnWindowInsetsChanged(insets: WindowInsetsCompat) {
 *      val isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
 *      if (!isImeVisible) {
 *        hideIme()
 *      }
 *   }
 *
 *   fun setOnInputListener(listener: ((text: String) -> Unit)) {
 *      this.listener = listener
 *   }
 *
 * }
 *
 * <style name="InputDialogStyle" parent="android:Theme.Dialog">
 *     <item name="android:windowBackground">@android:color/transparent</item>
 *     <item name="android:windowNoTitle">true</item>
 *     <item name="android:windowAnimationStyle">@null</item>
 *     <!-- 完全透明加入下面这句 -->
 *     <item name="android:backgroundDimEnabled">false</item>
 * </style>
 */
fun EditText?.showIme() {
    this ?: return
    val owner = getLifecycleOwner() ?: return
    focus()
    owner.schedule({
        showSoftInput()
    }, 200)
}

/**
 * 隐藏软键盘
 */
fun EditText?.hideIme() {
    this ?: return
    hideSoftInputFromWindow()
    clearFocus()
}

/**
 * 清除
 */
fun EditText?.clear() {
    this ?: return
    setText("")
    hideIme()
}

/**
 * 在光标位置插入文本；如果有选中文字，会直接替换选中内容
 */
fun EditText.insertAtCursor(text: String) {
    // 获取光标所在位置
    val pos = selectionStart
    // 获取EditText的文字
    val editable = editableText
    // 光标所在位置插入文字
    if (pos in editable.indices) {
        editable.insert(pos, text)
    } else {
        editable.append(text)
    }
}

/**
 * 安全选中光标 / 选中一段文本
 * @param start 起始位置
 * @param stop 结束位置；传 null 代表只定位光标
 */
fun EditText?.safeSelection(start: Int, stop: Int? = null) {
    this ?: return
    if (start !in 0..text.length) return
    try {
        if (stop == null) {
            setSelection(start)
        } else {
            setSelection(start, stop)
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

/**
 * 数学计算相关（加减乘除-》取值）
 * EditText.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
 */
fun EditText?.number(): String {
    this ?: return "0"
    return text.toString().ifEmpty { "0" }
}

fun EditText?.add(number: String?) {
    this ?: return
    setText(number().add(number))
}

fun EditText?.subtract(number: String?) {
    this ?: return
    setText(number().subtract(number))
}

fun EditText?.multiply(number: String?) {
    this ?: return
    setText(number().multiply(number))
}

fun EditText?.divide(number: String?, scale: Int = 0, roundingMode: RoundingMode = RoundingMode.DOWN) {
    this ?: return
    setText(number().divide(number, scale, roundingMode))
}

fun EditText?.isZero(): Boolean {
    this ?: return false
    return number() == "0"
}

/**
 * 追加 InputFilter，不会覆盖原有过滤器
 * @param filterList 待添加的过滤器实例
 */
fun EditText?.addFilter(vararg filterList: InputFilter) {
    this ?: return
    val currentFilters = filters ?: emptyArray()
    filters = currentFilters.plus(filterList)
}

/**
 * 追加 InputFilter，不会覆盖原有过滤器
 * @param filterClasses 待添加的过滤器实例
 */
fun EditText?.removeFilter(vararg filterClasses: Class<out InputFilter>) {
    this ?: return
    // 处理 filters 为 null 的情况，转为空列表
    val currentFilters = filters ?: emptyArray()
    // 过滤掉指定类型的Filter（保留非目标类型的）
    val newFilters = currentFilters.filter { filter ->
        // 只要Filter不属于传入的任意一个类型，就保留
        !filterClasses.any { it.isInstance(filter) }
    }
    // 重新设置筛选器
    filters = newFilters.toTypedArray()
}

/**
 * 自定义条件移除 InputFilter【内部】
 * @param func 返回 true 代表该 Filter 需要被删掉
 */
internal fun EditText?.removeFilter(func: (InputFilter) -> Boolean) {
    this ?: return
    // 安全获取当前筛选器列表（null 兜底为空列表）
    val currentFilters = filters?.toList() ?: emptyList()
    // 过滤掉要移除的 Filter（避免遍历删除的坑）
    val remainingFilters = currentFilters.filterNot(func)
    // 重新设置筛选器（转数组）
    filters = remainingFilters.toTypedArray()
}

/**
 * 手机号格式化：自动四位加空格
 * 注意：获取文本时自带空格，取值记得 replace(" ", "")
 * 1) 清除旧的 LengthFilter，避免冲突
 * 2) 最大限制 13 位（纯数字手机号）
 * 3) 输入类型为电话键盘
 * 4) 绑定生命周期，页面销毁自动移除 TextWatcher
 */
fun EditText.phoneSpaceLimit() {
    // 移除旧长度限制过滤器，防止重复冲突
    removeFilter { it is InputFilter.LengthFilter }
    // 最大 13 位
    addFilter(InputFilter.LengthFilter(13))
    // 电话输入键盘
    inputType = InputType.TYPE_CLASS_PHONE
    val watcher = SpaceTextWatcher(WeakReference(this))
    addTextChangedListener(watcher)
    getLifecycleOwner()?.lifecycle?.doOnDestroy {
        removeTextChangedListener(watcher)
    }
}

/**
 * EditText 不允许输入空格
 */
fun EditText?.spaceLimit(isIncludeExtraSpace: Boolean = false) {
    this ?: return
    removeFilter { it is SpaceInputFilter }
    addFilter(SpaceInputFilter(isIncludeExtraSpace))
}

/**
 * 限制输入内容仅为指定字符（白名单）
 * "0123456789."
 */
fun EditText?.whiteListLimit(allowed: CharArray) {
    this ?: return
    removeFilter { it is WhiteListFilter }
    addFilter(WhiteListFilter(allowed))
}

/**
 * 限制输入内容排除指定字符（黑名单）
 */
fun EditText?.blackListLimit(disallowed: CharArray) {
    this ?: return
    removeFilter { it is BlackListFilter }
    addFilter(BlackListFilter(disallowed))
}

/**
 * 限制输入框输入emoji
 */
fun EditText?.emojiLimit() {
    this ?: return
    removeFilter { it is NoEmojiFilter }
    addFilter(NoEmojiFilter())
}

/**
 * 限制只能输入中文和英文数字和符号
 */
fun EditText?.cjkLetterDigitUnderlineLimit() {
    this ?: return
    removeFilter { it is CjkLetterDigitUnderlineFilter }
    addFilter(CjkLetterDigitUnderlineFilter())
}

/**
 * EditText 输入金额小数限制
 */
fun EditText?.decimalLimit(decimalPoint: Int = 2) {
    this ?: return
    // 配置数字输入类型（支持小数、正负号）
    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
    // 移除已有的 DecimalInputFilter，避免重复添加
    removeFilter { it is DecimalInputFilter }
    // 添加新的小数筛选器
    addFilter(DecimalInputFilter(decimalPoint))
}

/**
 * 设置 EditText 输入的最大长度
 */
fun EditText?.maxLimit(maxLength: Int) {
    this ?: return
    removeFilter { it is InputFilter.LengthFilter }
    addFilter(InputFilter.LengthFilter(maxLength))
}

/**
 * 设置 EditText 输入数值的最大值
 */
fun EditText?.maxLimit(maxLength: Int, maxDecimal: Int) {
    this ?: return
    removeFilter(InputFilter.LengthFilter::class.java, NumberLimitFilter::class.java)
    addFilter(InputFilter.LengthFilter(maxLength + 1 + maxDecimal))
    addFilter(NumberLimitFilter(maxLength, maxDecimal))
}

/**
 * 按业务编码设置输入类型 [参考 TextView 内 getInputType() 方法]
 */
fun EditText?.inputType(inputType: Int) {
    this ?: return
    setInputType(
        when (inputType) {
            // text
            0 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
            // textPassword
            1 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            // phone
            2 -> InputType.TYPE_CLASS_PHONE
            // number
            3 -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_NORMAL
            // rate,numberDecimal
            9, 4 -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            // email
            5 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            // idcard,textVisiblePassword
            8, 6 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            // money
            7 -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            // text
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
        }
    )
}

/**
 * 设置输入法回车按键样式
 */
fun EditText?.imeOptions(imeOptions: Int) {
    this ?: return
    setImeOptions(
        when (imeOptions) {
            0 -> EditorInfo.IME_ACTION_DONE
            1 -> EditorInfo.IME_ACTION_GO
            2 -> EditorInfo.IME_ACTION_NEXT
            3 -> EditorInfo.IME_ACTION_NONE
            4 -> EditorInfo.IME_ACTION_PREVIOUS
            5 -> EditorInfo.IME_ACTION_SEARCH
            6 -> EditorInfo.IME_ACTION_SEND
            7 -> EditorInfo.IME_ACTION_UNSPECIFIED
            else -> EditorInfo.IME_ACTION_DONE
        }
    )
}

/**
 * 添加回车时的处理
 */
inline fun EditText?.onDone(crossinline listener: () -> Unit) {
    this ?: return
    setOnEditorActionListener { _, id, _ ->
        if (id == EditorInfo.IME_ACTION_SEARCH || id == EditorInfo.IME_ACTION_UNSPECIFIED || id == EditorInfo.IME_ACTION_DONE) {
            listener()
            hideIme()
            return@setOnEditorActionListener true
        }
        return@setOnEditorActionListener false
    }
}

/**
 * 禁止指定 EditText 获取焦点时自动弹出软键盘
 * 注意：
 * 1) SOFT_INPUT_STATE_ALWAYS_HIDDEN 是窗口全局策略，会影响本页面其他输入框；不需要全局控制可以删掉这一行
 * 2) showSoftInputOnFocus 正式公开于 API 26；低于 26 使用反射兜底，部分厂商 ROM 可能失效
 */
fun Activity?.hideSoftInputOnFocus(vararg edits: EditText?): ArrayList<EditText?>? {
    this ?: return null
    val list = listOf(*edits)
    // 建立对应的绑定关系，让 EditText 不再弹出系统的输入框
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    // api26+的版本已经公开了 setShowSoftInputOnFocus 不再需要反射
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        list.forEach { editText ->
            editText?.showSoftInputOnFocus = false
        }
    } else {
        try {
            val method = EditText::class.java.getMethod("setShowSoftInputOnFocus", Boolean::class.javaPrimitiveType)
            method.isAccessible = true
            list.forEach { editText ->
                editText?.let {
                    method.invoke(it, false)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    return list.toArrayList()
}

/**
 * 单选框状态改变
 */
fun CheckBox?.checked() {
    this ?: return
    isChecked = !isChecked
}

fun CheckBox?.checked(checked: Boolean) {
    this ?: return
    isChecked = checked
}

/**
 * 获取 RadioButton
 */
fun RadioGroup?.button(index: Int): RadioButton? {
    this ?: return null
    return getChildAt(index) as? RadioButton
}

fun RadioGroup?.checked(index: Int, checked: Boolean) {
    this ?: return
    button(index).checked(checked)
}

fun RadioButton?.checked(checked: Boolean) {
    this ?: return
    isChecked = checked
}

fun RadioGroup?.checkedIndex(): Int {
    this ?: return 0
    var ids = 0
    for (index in 0 until childCount) {
        if (button(index)?.isChecked.orFalse) {
            ids = index
            break
        }
    }
    return ids
}

/**
 * 由于 RadioGroup 继承的是线性布局，故而是不能自动换行的
 * 所以如果碰到单选需要换行的选项界面，采用约束布局绘制，获取其中的child进行强转换
 */
fun ConstraintLayout?.button(index: Int): RadioButton? {
    this ?: return null
    return getChildAt(index) as? RadioButton
}

fun ConstraintLayout?.checked(index: Int, checked: Boolean) {
    this ?: return
    for (position in 0 until childCount) {
        button(position).checked(false)
    }
    button(index).checked(checked)
}

fun ConstraintLayout?.checkedIndex(): Int {
    this ?: return 0
    var ids = 0
    for (index in 0 until childCount) {
        if (button(index)?.isChecked.orFalse) {
            ids = index
            break
        }
    }
    return ids
}

fun ConstraintLayout?.setOnCheckedChangeListener(listener: (index: Int) -> Unit = {}) {
    this ?: return
    for (index in 0 until childCount) {
        button(index)?.click {
            checked(index, true)
            listener.invoke(index)
        }
    }
}

/**
 * 简易 EditText 监听
 */
fun OnMultiTextWatcher.textWatchers(vararg views: EditText) {
    for (view in views) {
        view.addTextChangedListener(this)
    }
}

/**
 * 简易 EditText 输入监听
 */
interface OnMultiTextWatcher : TextWatcher {
    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
    }

    override fun afterTextChanged(s: Editable) {
    }
}