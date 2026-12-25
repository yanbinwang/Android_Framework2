package com.example.framework.utils.function.value

import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.text.Html
import android.text.Spanned
import android.util.Base64
import androidx.annotation.ColorInt
import androidx.core.graphics.toColorInt
import com.example.framework.utils.function.value.ELFormat.HEX_COLOR
import com.example.framework.utils.function.value.ELFormat.MOBILE
import com.vdurmont.emoji.EmojiManager
import com.vdurmont.emoji.EmojiParser
import java.util.regex.Pattern
import kotlin.math.pow

/**
 * 将 字节数组 转换成 Base64 编码
 * 用 Base64.DEFAULT 模式会导致加密的 text 下面多一行（在应用中显示是这样）
 */
fun ByteArray?.base64EncodeToString(flags: Int = Base64.NO_WRAP): String {
    this ?: return ""
    return Base64.encodeToString(this, flags)
}

fun ByteArray?.base64Encode(flags: Int = Base64.NO_WRAP): ByteArray {
    this ?: return ByteArray(0)
    return Base64.encode(this, flags)
}

/**
 * 将 Base64 字符串解码成字节数组
 */
fun String?.base64Decode(flags: Int = Base64.NO_WRAP): ByteArray {
    this ?: return ByteArray(0)
    return Base64.decode(this, flags)
}

/**
 * Uri 编码
 */
fun String?.uriEncode(): String? {
    this ?: return null
    return Uri.encode(this)
}

/**
 * Uri 解码
 */
fun String?.uriDecode(): String? {
    this ?: return null
    return Uri.decode(this)
}

/**
 * Unicode 编码转字符串
 * 支持 Unicode 编码和普通字符混合的字符串
 * @return 解码后的字符串
 * \u4f60\u597d -> 你好
 */
fun String?.unicodeDecode(): String? {
    this ?: return null
    val prefix = "\\u"
    if (indexOf(prefix).orZero < 0) return this
    val value = StringBuilder(length shr 2)
    val strings = split("\\\\u").toTypedArray()
    var hex: String
    var mix: String
    var hexChar: Char
    var ascii: Int
    var n: Int
    if (strings[0].isNotEmpty()) {
        // 处理开头的普通字符串
        value.append(strings[0])
    }
    try {
        for (i in 1 until strings.size) {
            hex = strings[i]
            if (hex.length > 3) {
                mix = ""
                if (hex.length > 4) {
                    // 处理 Unicode 编码符号后面的普通字符串
                    mix = hex.substring(4, hex.length)
                }
                hex = hex.take(4)
                try {
                    hex.toInt(16)
                } catch (e: Exception) {
                    e.printStackTrace()
                    // 不能将当前 16 进制字符串正常转换为 10 进制数字，拼接原内容后跳出
                    value.append(prefix).append(strings[i])
                    continue
                }
                ascii = 0
                for (j in hex.indices) {
                    hexChar = hex[j]
                    // 将 Unicode 编码中的 16 进制数字逐个转为 10 进制
                    n = hexChar.toString().toInt(16)
                    // 转换为 ASCII 码
                    ascii += n * 16.0.pow(hex.length - j - 1).toInt()
                }
                // 拼接解码内容
                value.append(ascii.toChar()).append(mix)
            } else {
                // 不转换特殊长度的 Unicode 编码
                value.append(prefix).append(hex)
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
        // Unicode 编码格式有误，解码失败
        return null
    }
    return value.toString()
}

/**
 * 千分位格式
 * 规则：绝对值小于 1000 不添加逗号；大于等于 1000 整数部分每三位加逗号，小数部分原样保留
 * 10000     -> 10,000
 * 12345.67  -> 12,345.67
 * -12345.67 -> -12,345.67
 * 999       -> 999
 * -999      -> -999
 */
fun String?.thousandsFormat(): String {
    // 空值兜底返回 "0"
    this ?: return "0"
    // 判断是否为负数
    val isNegative = this.startsWith('-')
    // 剥离负号，拿到绝对值字符串用于后续格式化
    val absoluteNumber = if (isNegative) this.drop(1) else this
    // 绝对值小于 1000，不需要千分位，直接返回原始字符串（保留负号）
    if (absoluteNumber.numberCompareTo("1000") == -1) return this
    // 按小数点分割整数部分、小数部分
    val numberPartList = absoluteNumber.split(".")
    // 取出整数部分
    val integerPart = if (numberPartList.safeSize > 1) numberPartList.safeGet(0) else absoluteNumber
    // 反转整数字符串，方便正则从后往前每三位插入逗号
    val reversedIntegerBuf = StringBuffer().append(integerPart).reverse()
    // 正则：匹配连续三位数字，后面还有数字时，在这一组后面追加逗号
    val formattedReversedNumber = Pattern.compile("(\\d{3})(?=\\d)").matcher(reversedIntegerBuf.toString()).replaceAll("$1,")
    // 再次反转，还原成正常顺序的带逗号整数部分
    val formattedIntegerPart = StringBuffer(formattedReversedNumber).reverse().toString()
    // 拼接结果：存在小数部分则原样拼接回去
    var resultNumber = formattedIntegerPart
    if (numberPartList.safeSize > 1) {
        val decimalPart = numberPartList.safeGet(1)
        resultNumber = "$resultNumber.$decimalPart"
    }
    // 如果原数是负数，补回负号
    return if (isNegative) "-${resultNumber}" else resultNumber
}

/**
 * 接取固定长度的字符串
 */
fun String?.fixLength(size: Int): String {
    this ?: return ""
    return if (length.orZero > size) {
        substring(0, size)
    } else {
        this
    }
}

/**
 * 长度限制
 */
fun String.limitLength(maxLength: Int = 3500): String {
    return if (this.length > maxLength) {
        this.substring(0, maxLength) + "..."
    } else {
        this
    }
}

/**
 * 富文本转化 Spannable
 */
fun String?.htmlToSpanned(): Spanned? {
    this ?: return null
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        Html.fromHtml(this, Html.FROM_HTML_MODE_LEGACY)
    } else {
        Html.fromHtml(this)
    }
}

/**
 * 从 URL 链接中提取指定名称的参数值
 * @param paramName 要提取的参数名
 * @return 匹配的参数值；无匹配 / URL 为空返回空字符串
 */
fun String?.urlParam(paramName: String): String {
    this ?: return ""
    // 先判断是否包含?，避免index=-1时substring(0)截取整个字符串
    val queryStartIndex = indexOf("?")
    if (queryStartIndex == -1) return ""
    val queryStr = substring(queryStartIndex + 1)
    val paramPairs = queryStr.split("&")
    for (pair in paramPairs) {
        // 用split("=", limit=2)精准拆分键值对，避免参数值含=的情况（比如param=123=456）
        val keyValue = pair.split("=", limit = 2)
        if (keyValue.size == 2 && keyValue[0] == paramName) {
            return keyValue[1] // 直接返回值，无需replace，更高效
        }
    }
    return ""
}

/**
 * 给 URL 追加单个参数，自动编码参数值
 * @param key 参数名，为空/空白不追加
 * @param value 参数值，为空/空白不追加
 * @return 追加参数后的新 URL；条件不满足返回原 URL
 */
fun String?.appendUrlParam(key: String?, value: String?): String? {
    if (this.isNullOrEmpty() || key.isNullOrBlank() || value.isNullOrBlank()) {
        return this
    }
    val encodedValue = Uri.encode(value)
    return if (this.contains("?")) {
        "$this&$key=$encodedValue"
    } else {
        "$this?$key=$encodedValue"
    }
}

/**
 * 检测正则
 */
fun String?.matchesRegex(regex: String): Boolean {
    this ?: return false
    return this.matches(Regex(regex))
}

/**
 * 隐藏手机号码的中间4位
 */
fun String?.hidePhoneNumber(): String {
    this ?: return ""
    // 先校验是否为合法手机号
    if (!this.matchesRegex(MOBILE)) return this
    return buildString {
        append(this@hidePhoneNumber.substring(0, 3)) // 前3位
        append("****") // 中间4位替换为*
        append(this@hidePhoneNumber.substring(7)) // 后4位
    }
}

/**
 * 安全解析颜色字符串为 [ColorInt]
 * 约定：必须传入带 # 的标准色值：#RGB / #ARGB / #RRGGBB / #AARRGGBB
 * @param defaultColor 格式非法、null 时返回的默认颜色
 * @return 符合规范的 32 位 ARGB [ColorInt]
 */
@ColorInt
fun String?.parseColor(defaultColor: Int = Color.WHITE): Int {
    this ?: return defaultColor
    if (!this.matchesRegex(HEX_COLOR)) return defaultColor
    return try {
        toColorInt()
    } catch (_: IllegalArgumentException) {
        defaultColor
    }
}

/**
 * 判断字符串是否包含 Emoji
 * @return 字符串非空且包含 emoji-java 词库识别到的 Emoji 时返回 true；null 返回 false
 */
fun String?.containsEmoji(): Boolean {
    this ?: return false
    return EmojiManager.containsEmoji(this)
}

/**
 * 剔除字符串内所有识别到的 Emoji
 */
fun String?.removeAllEmojis(): String? {
    this ?: return null
    return EmojiParser.removeAllEmojis(this)
}

/**
 * 将字符串内识别到的 Emoji 替换为两个半角空格
 */
fun String?.replaceAllEmojisWithSpaces(): String? {
    this ?: return null
    return EmojiParser.parseFromUnicode(this) { "\u0020\u0020" }
}

// <editor-fold defaultstate="collapsed" desc="EL表达式">
object ELFormat {
    // 手机号：1 开头，后面 10 位数字
    const val MOBILE = "^1[0-9]{10}$"
    // 邮箱
    const val EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+\$"
    // 密码：6~20 位，数字+字母混合，不能纯数字、不能纯字母
    const val PASSWORD = "^(?![0-9]+\$)(?![a-zA-Z]+\$)[0-9A-Za-z]{6,20}\$"
    // 十六进制颜色串 约定：必须带 #，支持 #RGB / #ARGB / #RRGGBB / #AARRGGBB
    const val HEX_COLOR = "^#([0-9A-Fa-f]{3}|[0-9A-Fa-f]{4}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$"
}
// </editor-fold>