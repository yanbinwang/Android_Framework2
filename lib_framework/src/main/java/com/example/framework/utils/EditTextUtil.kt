package com.example.framework.utils

import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.text.Spanned
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.View
import android.widget.EditText
import com.example.framework.utils.function.value.numberCompareTo
import com.example.framework.utils.function.value.orZero
import com.example.framework.utils.function.view.decimalLimit
import com.example.framework.utils.function.view.text
import com.vdurmont.emoji.EmojiManager
import java.lang.ref.WeakReference

// <editor-fold defaultstate="collapsed" desc="输入监听">
/**
 * 数值范围钳位：失焦自动吸附到 [minValue, maxValue] 区间
 * 注意：
 * 1) init 会覆盖 inputType 为带符号小数数字；会覆盖原有 onFocusChangeListener
 * 2) 空文本会按 numberCompareTo 规则判定，小于 min 时自动填充 min
 * 3) 依赖外部扩展：text()、numberCompareTo()、decimalLimit()
 * 4) 不自动解绑焦点监听，业务不再使用时注意生命周期
 */
class RangeLimit(private val editTextRef: WeakReference<EditText>?, autoClampOnLoseFocus: Boolean = true) {
    private var minValue: String? = null
    private var maxValue: String? = null
    private val editText get() = editTextRef?.get()

    init {
        editText?.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        editText?.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && autoClampOnLoseFocus) {
                clampAndGet()
            }
        }
    }

    /**
     * 设置范围与小数位数限制
     * @param minValue 最小值，null 代表不限制下限
     * @param maxValue 最大值，null 代表不限制上限
     * @param digits 小数位数；-1 = 不追加小数限制
     */
    fun setRange(minValue: String? = null, maxValue: String? = null, digits: Int? = -1) {
        this.minValue = minValue
        this.maxValue = maxValue
        if (digits != -1) {
            editText?.decimalLimit(digits.orZero)
        }
    }

    /**
     * 校验当前值，超出范围则修正并回写输入框，返回合规字符串
     * @return 落在区间内的结果
     */
    fun clampAndGet(): String {
        val currentText = editText.text()
        val compareResult = compareAgainstRange()
        val resultText = when (compareResult) {
            -1 -> minValue.orEmpty()
            1 -> maxValue.orEmpty()
            else -> currentText
        }
        if (resultText != currentText) {
            editText?.setText(resultText)
        }
        return resultText
    }

    /**
     * 对比当前文本和区间
     * @return -1：小于下限，0：正常，1：大于上限
     */
    private fun compareAgainstRange(): Int {
        val text = editText.text()
        if (!minValue.isNullOrEmpty() && text.numberCompareTo(minValue) == -1) {
            return -1
        }
        if (!maxValue.isNullOrEmpty() && text.numberCompareTo(maxValue) == 1) {
            return 1
        }
        return 0
    }

}

/**
 * 银行卡/号码 每 N 位自动插入空格 TextWatcher
 * @param viewRef 目标输入框弱引用
 * @param offset 几位插入一个空格，默认 4
 */
class SpaceTextWatcher @JvmOverloads constructor(private val viewRef: WeakReference<EditText>?, private val offset: Int = DEFAULT_OFFSET) : TextWatcher {
    // 改变之前的文本长度
    private var beforeTextLength = 0
    // 改变之后的文本长度
    private var afterTextLength = 0
    // 改变之前去除空格的文本长度
    private var beforePureNumberLength = 0
    // 改变之后去除空格的文本长度
    private var afterPureNumberLength = 0
    // 目标光标的位置
    private var cursorPosition = 0
    // 之前光标的位置(可判断用户是否做删除操作)
    private var beforeCursorPosition = 0
    // 改变前有多少空格
    private var beforeSpaceCount = 0
    // 被覆盖的空格数
    private var coveredSpaceCount = 0
    // 复制的字符数(不包括空格)
    private var pasteCharCount = 0
    // 是否选中空格覆盖
    private var isCoverSpace = false
    // 是否是粘贴(此粘贴非彼粘贴)
    private var isPaste = false
    // 是否需要进行格式化字符串操作
    private var needFormat = false
    // 记录目标字符串
    private val buffer = StringBuffer()
    // 获取输入框
    private val editText get() = viewRef?.get()

    companion object {
        // 默认4位插入空格
        private const val DEFAULT_OFFSET = 4
        // 空格字符常量
        private const val SPACE_CHAR = '\u0020'
        // 所有需要过滤/替换的空格类型（覆盖常见空格）
        private val ALL_SPACE_CHARS = charArrayOf(
            '\u0020', // 半角空格
            '\u3000', // 全角空格（中文空格）
            '\u00A0', // 不换行空格
            '\u2000', // 中文全角空格变体
            '\u2001', // 中文全角空格变体
            '\u2002', // 中文全角空格变体
            '\u2003', // 中文全角空格变体
            '\t'      // 制表符（也视为空格）
        )
    }

    init {
        if (editText?.inputType == InputType.TYPE_CLASS_NUMBER || editText?.inputType == InputType.TYPE_CLASS_PHONE || editText?.inputType == InputType.TYPE_CLASS_TEXT) {
            editText?.inputType = InputType.TYPE_CLASS_TEXT
            // 当InputType为Number时，手动设置我们的Listener
            editText?.keyListener = object : DigitsKeyListener() {
                private val mAccepted = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', SPACE_CHAR)

                override fun getAcceptedChars(): CharArray {
                    return mAccepted
                }
            }
        } else if (editText?.inputType != InputType.TYPE_CLASS_TEXT) {
            // 仅支持Text及Number类型的EditText
            throw IllegalArgumentException("EditText only support TEXT and NUMBER InputType！")
        }
    }

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        beforeTextLength = s.length
        // 移除所有类型空格，计算纯数字长度
        beforePureNumberLength = removeAllSpaces(s.toString()).length
        // 空安全：selectionEnd为空时默认0
        beforeCursorPosition = editText?.selectionEnd.orZero
        // 重置缓冲区，避免残留数据
        if (buffer.isNotEmpty()) {
            buffer.delete(0, buffer.length)
        }
        // 统计所有类型空格的数量
        beforeSpaceCount = countAllSpaces(s)
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
        afterTextLength = s.length
        // 移除所有类型空格，计算纯数字长度
        afterPureNumberLength = removeAllSpaces(s.toString()).length
        // 判断是否为粘贴操作（批量输入≥2位且offset≥2）
        isPaste = offset in 2..count
        pasteCharCount = if (isPaste) count else 0
        // 无需格式化的场景：已触发过格式化/文本过短/无有效变化
        needFormat = when {
            needFormat -> {
                needFormat = false
                false
            }
            afterTextLength <= offset - 1 -> false
            beforeTextLength == afterTextLength && beforePureNumberLength == afterPureNumberLength -> false
            else -> true
        }
        // 计算是否选中空格覆盖及覆盖数量
        isCoverSpace = !(before == 1 && count == 0) && (beforeTextLength - beforeSpaceCount - before + count != afterPureNumberLength)
        coveredSpaceCount = if (isCoverSpace) {
            afterPureNumberLength - (beforeTextLength - beforeSpaceCount - before + count)
        } else {
            0
        }
    }

    override fun afterTextChanged(s: Editable) {
        if (!needFormat || editText == null) return
        // 记录光标位置（空安全兜底）
        cursorPosition = editText?.selectionEnd ?: 0
        // 移除所有类型的空格，只保留数字
        buffer.append(removeAllSpaces(s.toString()))
        // 按 offset 位数插入【标准半角空格】格式化
        var index = 0
        var addedSpaceCount = 0
        while (index < buffer.length) {
            val spacePosition = offset * (1 + addedSpaceCount) + addedSpaceCount - 1
            if (index == spacePosition) {
                // 只插入标准半角空格
                buffer.insert(index, SPACE_CHAR)
                addedSpaceCount++
            }
            index++
        }
        // 修正光标位置（适配粘贴/空格覆盖/删除操作）
        when {
            isPaste -> {
                cursorPosition += pasteCharCount / offset
                isPaste = false
            }
            isCoverSpace -> cursorPosition += coveredSpaceCount
            (cursorPosition + 1) % (offset + 1) == 0 -> {
                cursorPosition += if (beforeCursorPosition <= cursorPosition) 1 else -1
            }
        }
        // 替换文本并设置光标（防越界+空安全）
        val str = buffer.toString()
        cursorPosition = cursorPosition.coerceIn(0, str.length)
        s.replace(0, s.length, str)
        try {
            Selection.setSelection(editText?.text, cursorPosition)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // 重置状态，避免下次处理污染
        resetState()
    }

    /**
     * 移除字符串中所有类型的空格（半角/全角/制表符等）
     */
    private fun removeAllSpaces(str: String): String {
        return str.replace(Regex("[" + ALL_SPACE_CHARS.concatToString() + "]"), "")
    }

    /**
     * 统计字符串中所有类型的空格数量
     */
    private fun countAllSpaces(s: CharSequence): Int {
        var count = 0
        for (c in s) {
            if (c in ALL_SPACE_CHARS) {
                count++
            }
        }
        return count
    }

    /**
     * 重置所有状态变量，避免多次操作后状态残留
     */
    private fun resetState() {
        beforeTextLength = 0
        afterTextLength = 0
        beforePureNumberLength = 0
        afterPureNumberLength = 0
        cursorPosition = 0
        beforeCursorPosition = 0
        beforeSpaceCount = 0
        coveredSpaceCount = 0
        pasteCharCount = 0
        isCoverSpace = false
        isPaste = false
        needFormat = false
        buffer.delete(0, buffer.length)
    }

}

/**
 * 空白字符拦截器，仅过滤新增输入
 * @param isIncludeExtraSpace true：额外包含全角空格\u3000、不间断空格\u00A0；false：仅 \s
 * 1) \s 包含：半角空格\u0020、制表符\t、换行\n、回车\r、换页\f
 * 2) 已有文本不会被自动清理
 */
class SpaceInputFilter(private val isIncludeExtraSpace: Boolean = false) : InputFilter {

    companion object {
        private val ALL_WHITESPACE_REGEX = Regex("[\\s\u3000\u00A0]")
        private val WHITESPACE_REGEX = Regex("\\s")
    }

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        // 空输入（删除/回退）直接放行
        if (source.isNullOrEmpty()) return null
        // 过滤所有空白字符：半角空格、全角空格、制表符、换行、回车等
        val regex = if (isIncludeExtraSpace) ALL_WHITESPACE_REGEX else WHITESPACE_REGEX
        val filtered = source.toString().replace(regex, "")
        // 如果过滤后为空，说明输入的全是空白字符，直接拦截
        return filtered.ifEmpty { "" }
    }

}

/**
 * 字符白名单输入过滤器，仅过滤新增输入
 * @param allowed 允许输入的字符数组
 * 注意：已有文本不会被自动校验清理
 */
class WhiteListFilter(private val allowed: CharArray) : InputFilter {

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        // 空安全兜底：source 为 null 直接视为空字符串，避免后续操作 NPE
        if (source.isNullOrEmpty()) return null
        // 限定遍历的上下界，避免越界 (确保 start≥0，end≤source 长度)
        val actualStart = start.coerceAtLeast(0)
        val actualEnd = end.coerceAtMost(source.length)
        // 遍历有效范围的字符
        val sb = StringBuilder()
        for (i in actualStart until actualEnd) {
            // 此时i一定在 [0, source.length] 范围内，无越界风险
            val char = source[i]
            // 只保留白名单内的字符
            if (allowed.contains(char)) {
                sb.append(char)
            }
        }
        // 筛选结果处理：空则返回 ""（禁止输入）非空返回筛选结果
        return sb.toString().takeIf { it.isNotEmpty() } ?: ""
    }

}

/**
 * 字符黑名单输入过滤器，仅过滤新增输入
 * @param disallowed 禁止输入的字符数组
 * 注意：已有文本不会被自动校验清理
 */
class BlackListFilter(private val disallowed: CharArray) : InputFilter {

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        // 空安全兜底：source 为 null 直接视为空输入，放行（删除/回退操作）
        if (source.isNullOrEmpty()) return null
        // 限定遍历范围，避免越界/负数 (起始索引 ≥0，结束索引 ≤source 长度)
        val actualStart = start.coerceAtLeast(0)
        val actualEnd = end.coerceAtMost(source.length)
        // 遍历有效范围，排除黑名单字符
        val sb = StringBuilder()
        for (i in actualStart until actualEnd) {
            // 索引绝对安全，无越界风险
            val char = source[i]
            // 只保留「不在黑名单」的字符
            if (!disallowed.contains(char)) {
                sb.append(char)
            }
        }
        // 结果处理：空则返回""（禁止输入），非空返回筛选结果
        return sb.toString().takeIf { it.isNotEmpty() } ?: ""
    }

}

/**
 * 禁止输入 Emoji 过滤器，仅过滤新增输入
 * 注意：已有文本不会被自动校验清理
 * SDK 36+ 使用系统 Character.isEmoji；低版本依赖 emoji-java
 */
class NoEmojiFilter : InputFilter {

    companion object {

        /**
         * 判断指定 Unicode 码点是否为独立 Emoji
         * 注意：低版本使用 emoji-java 词库判断，组合 Emoji 中的 ZWJ、肤色修饰符、变体选择符等附属码点可能返回 false
         * @param codePoint 完整 Unicode 码点，例如 0x1F600 代表 😀
         * @return 合法且被识别为 Emoji 时返回 true
         */
        private fun isEmojiCodePoint(codePoint: Int): Boolean {
            // 先判断这个整数是不是合法的 Unicode 码点 (部分 Emoji 超过了单个 Char 的范围，需要两个 Char 表示)
            if (!Character.isValidCodePoint(codePoint)) {
                return false
            }
            // 由 Android 系统判断这个码点是否属于 Emoji
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                return Character.isEmoji(codePoint)
            }
            // 使用 emoji-java 判断刚构造出来的字符串是不是 Emoji
            val text = String(Character.toChars(codePoint))
            return EmojiManager.isEmoji(text)
        }

    }

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        // 空安全兜底：source 为 null 直接放行（删除/回退操作）
        if (source.isNullOrEmpty()) return null
        // 索引安全：限定遍历范围
        val actualStart = start.coerceAtLeast(0)
        val actualEnd = end.coerceAtMost(source.length)
        // 遍历有效范围，只保留非 Emoji 字符
        val sb = StringBuilder()
        var index = actualStart
        while (index < actualEnd) {
            // 从 source 的 index 位置开始，读取当前这个 Unicode 字符对应的完整码点
            val codePoint = Character.codePointAt(source, index)
            if (!isEmojiCodePoint(codePoint)) {
                sb.appendCodePoint(codePoint)
            }
            index += Character.charCount(codePoint)
        }
        // 结果处理：空则返回""（禁止输入），非空返回筛选结果
        return sb.toString().takeIf { it.isNotEmpty() } ?: ""
    }

}

/**
 * 仅允许输入中文、字母、数字、下划线过滤器，仅过滤新增输入
 * 注意：已有文本不会被自动校验清理
 */
class CjkLetterDigitUnderlineFilter : InputFilter {

    companion object {
        /**
         * 判断字符是否属于 CJK 相关字符，排除预定义的一批中文标点
         * 注意：包含 CJK 统一汉字、兼容汉字、扩展 A，以及部分符号区块；不是严格“仅汉字”判断
         */
        private val excludedCjkPunct = charArrayOf(
            '」', '，', '。', '？', '…', '：', '～', '【', '＃', '、', '％',
            '＊', '＆', '＄', '（', '‘', '’', '“', '”', '『', '〔', '｛',
            '【', '￥', '￡', '‖', '〖', '《', '「', '》', '〗', '】', '｝',
            '〕', '』', '”', '）', '！', '；', '—')

        /**
         * 判断字符是否属于 CJK 相关字符，排除自定义中文标点
         * 注意：包含 CJK 统一汉字、兼容汉字、扩展 A 以及相关符号区块；不是严格仅汉字判断
         */
        private fun isCjkCharSkipCustomPunct(c: Char): Boolean {
            for (param in excludedCjkPunct) {
                if (param == c) return false
            }
            val ub = Character.UnicodeBlock.of(c)
            return ub === Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || ub === Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                    || ub === Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                    || ub === Character.UnicodeBlock.GENERAL_PUNCTUATION
                    || ub === Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                    || ub === Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
        }
    }

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        // 空安全兜底：source 为 null 直接放行（删除/回退操作）
        if (source.isNullOrEmpty()) return null
        // 索引安全：限定遍历范围，避免越界/负数
        val actualStart = start.coerceAtLeast(0)
        val actualEnd = end.coerceAtMost(source.length)
        // 遍历有效范围，保留合法字符（和你原有逻辑完全一致）
        val sb = StringBuilder()
        for (i in actualStart until actualEnd) {
            val char = source[i]
            // 保留合法字符：中文、字母、数字、下划线（和你原逻辑一模一样）
            if (isCjkCharSkipCustomPunct(char) || Character.isLetterOrDigit(char) || char == '_') {
                sb.append(char)
            }
        }
        // 结果处理：空则返回""（禁止输入），非空返回筛选结果
        return sb.toString().takeIf { it.isNotEmpty() } ?: ""
    }

}

/**
 * 数值输入长度过滤器，仅过滤新增输入
 * 限制：整数部分最大位数、小数点后最大小数位数
 * 注意：只控制字符长度，不是限制数字大小；已有文本不会自动校验清理
 */
class NumberLimitFilter(private val maxIntLength: Int, private val maxDecimal: Int) : InputFilter {

    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence {
        val safeSource = source ?: ""
        if (safeSource == "." && dest.toString().isEmpty()) {
            return if (maxDecimal == 0) {
                "0"
            } else {
                "0."
            }
        }
        if (dest.toString().contains(".")) {
            val index = dest.toString().indexOf(".")
            val length1 = dest.toString().substring(0, index).length
            val length2 = dest.toString().substring(index).length
            if (length1 >= maxIntLength && dstart < index) {
                return ""
            }
            if (length2 >= maxDecimal + 1 && dstart > index) {
                return ""
            }
        } else {
            val length1 = dest.toString().length
            if (maxDecimal == 0 && source == ".") {
                return ""
            } else if ((length1 >= maxIntLength) and (source != ".")) {
                return ""
            }
        }
        return safeSource
    }

}

/**
 * 小数金额输入过滤器，仅过滤新增输入
 * 限制：小数点后位数、不能多个小数点、禁止 0 开头非法数字（允许 0.xx）
 * 注意：已有文本不会自动校验清理
 *
 * 代码实例：
 * val filters = arrayOf<InputFilter>(DecimalInputFilter())
 * it.filters = filters
 *
 * <EditText
 *    android:id="@+id/et_integral"
 *    android:layout_width="0dp"
 *    android:layout_height="match_parent"
 *    android:layout_weight="1"
 *    android:background="@null"
 *    android:ellipsize="end"
 *    android:hint="请输入积分充值数额"
 *    android:inputType="numberDecimal"
 *    android:lines="1"
 *    android:textColor="@color/textPrimary"
 *    android:textColorHint="@color/textHint"
 *    android:textSize="30mm"
 *    android:textStyle="bold" />
 */
class DecimalInputFilter(private val decimalPoint: Int = 2) : InputFilter {
    private val point = "."
    private val zero = "0"
    private val maxValue = Int.MAX_VALUE // 输入的最大金额

    /**
     * @param source    新输入的字符串
     * @param start     新输入的字符串起始下标，一般为0
     * @param end       新输入的字符串终点下标，一般为source长度-1
     * @param dest      输入之前文本框内容
     * @param dstart    原内容起始坐标，一般为0
     * @param dend      原内容终点坐标，一般为dest长度-1
     * @return          输入内容
     */
    override fun filter(source: CharSequence?, start: Int, end: Int, dest: Spanned?, dstart: Int, dend: Int): CharSequence? {
        val sourceText = source?.toString().orEmpty()
        val destText = dest?.toString().orEmpty()
        // 删除/回退键直接放行
        if (sourceText.isEmpty()) return null
        // 拼接输入后的完整文本（基于最终文本判断，而非光标位置）
        val newText = destText.substring(0, dstart) + sourceText + destText.substring(dend)
        // 拦截多个小数点（inputType 允许输入多个，需要 Filter 拦截）
        if (newText.split(point).size > 2) {
            return ""
        }
        // 精准判断小数位数（修复你原代码的核心错误）
        if (newText.contains(point)) {
            val pointIndex = newText.indexOf(point)
            val decimalLength = newText.length - pointIndex - 1
            if (decimalLength > decimalPoint) {
                return ""
            }
        }
        // 0开头逻辑
        if (newText.startsWith(zero) && newText.length > 1) {
            // 0开头且第二位不是小数点，拦截（禁止0123，允许0.12）
            if (!newText.startsWith("$zero$point")) {
                return ""
            }
        }
        // 校验最大值（捕获异常，避免崩溃）
        return try {
            val value = newText.toDouble()
            if (value > maxValue) "" else null
        } catch (_: NumberFormatException) {
            // 处理 123.、.12 等非完整数字场景，暂时放行（后续输入会重新校验）
            null
        }
    }
}
// </editor-fold>