package com.example.common.utils.function

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.FontRes
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmapOrNull
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.example.common.R
import com.example.framework.utils.function.color
import com.example.framework.utils.function.font
import com.example.framework.utils.function.value.toSafeFloat
import com.example.framework.utils.function.value.toSafeInt

/**
 * 读取 mipmap 下的图片
 */
fun Context?.decodeResource(id: Int, opts: BitmapFactory.Options? = null): Bitmap? {
    this ?: return null
    return BitmapFactory.decodeResource(this.resources, id, opts)
}

/**
 * 读取 assets 目录下文件并解码 Bitmap
 * @param filePath assets 内相对路径
 * @param outPadding 输出矩形，仅对 NinePatch(.9.png) 生效，接收 .9 图定义的内容内边距；普通图片该值无意义，传 null 即可
 * @param opts 解码参数，可配置 inJustDecodeBounds 只获取尺寸、采样等
 * @return 解码成功返回 Bitmap；上下文为空、文件不存在、解码异常返回 null
 * 注意：属于阻塞 IO + 图像解码，禁止主线程直接调用；协程使用建议外层 withContext(Dispatchers.IO)
 * "share/img_order_share_logo.webp".decodeAsset()
 * 配置高清解码参数
 * val options = BitmapFactory.Options().apply {
 * // 强制用最高精度格式（支持透明+全色域，4字节/像素）
 * inPreferredConfig = Bitmap.Config.ARGB_8888
 * // 禁用系统自动缩放（避免加载时就压缩像素）
 * inScaled = false
 * // 禁用内存复用（避免复用低精度 Bitmap 的内存，导致细节丢失）
 * inMutable = false
 * }
 */
fun Context?.decodeAssets(filePath: String, outPadding: Rect? = null, opts: BitmapFactory.Options? = null): Bitmap? {
    this ?: return null
    return runCatching {
        assets.open(filePath).use {
            BitmapFactory.decodeStream(it, outPadding, opts)
        }
    }.getOrNull()
}

/**
 * 获取路径图片的原始宽高（单位：原始像素，与设备密度无关）
 * 选择图片等边裁剪时，可使用当前方法获取对应宽高
 */
fun String?.decodeOriginalDimensions(): IntArray {
    this ?: return intArrayOf(0, 0)
    val options = BitmapFactory.Options()
    // 不加载图片到内存，只获取图片的尺寸信息
    options.inJustDecodeBounds = true
    BitmapFactory.decodeFile(this, options)
    // options.outWidth 和 options.outHeight 包含了图片的宽度和高度
    val width = options.outWidth
    val height = options.outHeight
    return intArrayOf(width, height)
}

/**
 * 获取 BitmapDrawable 经过密度缩放后的显示尺寸（单位：px，受设备密度影响）
 */
fun BitmapDrawable?.decodeDisplayDimensions(): IntArray {
    this ?: return intArrayOf(0, 0)
    val displayWidth = intrinsicWidth
    val displayHeight = intrinsicHeight
    // 负值表示 drawable 无固有尺寸（如纯色 ColorDrawable 误转）
    return if (displayWidth >= 0 && displayHeight >= 0) {
        intArrayOf(displayWidth, displayHeight)
    } else {
        intArrayOf(0, 0)
    }
}

/**
 * 获取 xml 绘制的 layer 的其中一个图片的边距
 */
fun LayerDrawable?.getLayerInsets(targetItemIndex: Int): IntArray {
    this ?: return intArrayOf(0, 0, 0, 0)
    return try {
        val start = getLayerInsetStart(targetItemIndex)
        val top = getLayerInsetTop(targetItemIndex)
        val end = getLayerInsetEnd(targetItemIndex)
        val bottom = getLayerInsetBottom(targetItemIndex)
        intArrayOf(start, top, end, bottom)
    } catch (e: Exception) {
        e.printStackTrace()
        intArrayOf(0, 0, 0, 0)
    }
}

/**
 * 判断一个路径地址是否为一张图片
 * inJustDecodeBounds=true 不会把图片放入内存，只会获取宽高，判断当前路径是否为图片，是的话捕获文件路径
 */
fun String?.isDecodableImage(): Boolean {
    this ?: return false
    return try {
        // 检查文件是否存在
        if (!isExists()) return false
        // 仅获取图片宽高信息
        val (width, height) = decodeOriginalDimensions()
        // 有效图片的宽高必须大于0
        width > 0 && height > 0
    } catch (e: Exception) {
        // 捕获文件操作异常
        e.printStackTrace()
        false
    }
}

/**
 * 根据压缩格式获取对应的文件后缀（不含点号），与 [Bitmap.CompressFormat.from] 互为逆向映射
 * 注意：from() 的入参为 MIME type 而非文件后缀
 */
@Suppress("NewApi", "DEPRECATION")
fun Bitmap.CompressFormat.suffix(): String {
    return when (this) {
        Bitmap.CompressFormat.JPEG -> "jpg"
        Bitmap.CompressFormat.PNG -> "png"
        Bitmap.CompressFormat.WEBP, Bitmap.CompressFormat.WEBP_LOSSY, Bitmap.CompressFormat.WEBP_LOSSLESS -> "webp"
        else -> "jpg"
    }
}

/**
 * 提取 Bitmap 在 x 轴中心点颜色
 */
@ColorInt
fun Bitmap?.getCenterPixelColor(): Int {
    // 如果 Bitmap 为空，返回默认颜色值
    this ?: return Color.WHITE
    // 计算中心坐标
    val centerX = width / 2
    // Y 轴取第1个像素（索引从0开始）
    val topY = 0
    // 确保坐标在有效范围内
    return if (centerX in 0 until width && topY in 0 until height) {
//        getPixel(centerX, topY)
        get(centerX, topY)
    } else {
        Color.WHITE
    }
}

/**
 * 创建自适应风格 Icon，自动版本兼容
 * @param targetWidth 目标像素宽，>0
 * @param targetHeight 目标像素高，>0
 * @param filter 是否开启缩放抗锯齿
 * @return 缩放后生成 Icon；原图为空 / 尺寸非法 / 缩放失败 返回 null
 * 注意：
 * 1) O+：TYPE_ADAPTIVE_BITMAP，系统会按 Launcher 蒙版裁切；预先缩放控制素材大小作为保底；
 * 2) 低于 O：无自适应能力，降级为普通位图 Icon，原样展示；
 * 3) 自适应图标建议主体放在中间安全区，避免被裁切；
 *  (1) decodeResource 读取到本地图片
 *  (2) 通过 X.pt 转换想要的大小，调用该函数，取得特定的 Icon
 *  (3) 使用方式
 *   类型	                  创建方式	                          典型场景
 * 资源引用	        Icon.createWithResource(pkg, resId)	     应用内 drawable/mipmap
 * Bitmap	        Icon.createWithBitmap(bitmap)	         动态生成的图标
 * Content URI	    Icon.createWithContentUri(uri)	         文件/数据库中的图标
 * Data bytes	    Icon.createWithData(bytes, offset, len)	 内存中的原始图片数据
 * Adaptive Icon	Icon.createWithAdaptiveBitmap(bitmap)	 支持自适应裁剪的图标
 */
fun Bitmap?.getAdaptiveIcon(targetWidth: Int, targetHeight: Int, filter: Boolean = true): Icon? {
    this ?: return null
    val scaledBitmap = scaleBitmap(targetWidth, targetHeight, filter) ?: return null
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // 自适应位图 Icon，TYPE_ADAPTIVE_BITMAP，给快捷方式、分享表、启动器这类地方用；系统会按当前设备的图标蒙版（圆形 / 圆角 / 方圆形）去裁切它
        Icon.createWithAdaptiveBitmap(scaledBitmap)
    } else {
        // 普通位图 Icon，TYPE_BITMAP，长啥样就原样展示，系统一般不会自动套设备蒙版；适合通知、普通小图标
        Icon.createWithBitmap(scaledBitmap)
    }
}

/**
 * 重设 Bitmap 大小，保持图片比例并进行边界检查
 *  postScale：追加叠加，多次调用就连续复合变换
 *  setScale：重置矩阵，直接丢弃全部历史变换，仅保留本次缩放
 * @param targetWidth 目标宽度，必须大于0
 * @param targetHeight 目标高度，必须大于0
 * @param filter 是否启用抗锯齿，true 表示边缘更平滑
 * @return 缩放后的 Bitmap，若原 Bitmap 为空或参数无效则返回 null
 */
fun Bitmap?.scaleBitmap(targetWidth: Int, targetHeight: Int, filter: Boolean = true): Bitmap? {
    this ?: return null
    // 校验目标尺寸有效性
    if (targetWidth <= 0 || targetHeight <= 0) {
        return null
    }
    // 如果目标尺寸与原始尺寸相同，直接返回原 Bitmap
    if (targetWidth == width && targetHeight == height) {
        return this
    }
    return try {
        // 生成缩放图片,并开启抗锯齿(filter=true)
        val result = scale(targetWidth, targetHeight, filter)
        /**
         * 只有当新 bitmap 与原 bitmap 不是同一个对象时才回收原 bitmap
         * 当缩放比例为 1:1（目标尺寸与原图尺寸完全一致,如果传入的 targetWidth 等于 Bitmap 原始宽度、targetHeight 等于原始高度（比如原始 Bitmap 是 500x500，目标尺寸也是 500x500），就属于 “1:1 缩放）
         * 系统对 Bitmap 进行了复用优化（虽然少见，但 Android 框架存在类似优化逻辑）
         * 这时此时如果 resultBitmap === this 时，直接调用 recycle() 会导致：
         * 新返回的 resultBitmap 也被回收，变成无效对象
         * 后续使用该 Bitmap 会抛出异常（Canvas: trying to use a recycled bitmap）
         */
        if (result !== this) {
            safeRecycle()
        }
        result
    } catch (e: Exception) {
        // 捕获可能的异常（如内存不足）
        e.printStackTrace()
        safeRecycle()
        null
    }
}
//fun Bitmap?.scaleBitmap(targetWidth: Int, targetHeight: Int): Bitmap? {
//    this ?: return null
//    // 校验目标尺寸有效性
//    if (targetWidth <= 0 || targetHeight <= 0) {
//        return null
//    }
//    // 原始宽高
//    val originalWidth = width
//    val originalHeight = height
//    // 如果目标尺寸与原始尺寸相同，直接返回原Bitmap
//    if (targetWidth == originalWidth && targetHeight == originalHeight) {
//        return this
//    }
//    // 按传入的目标宽高独立计算 X/Y 轴缩放比，强制拉伸/缩放至指定尺寸
//    val scaleWidth = targetWidth.toSafeFloat() / originalWidth.toSafeFloat()
//    val scaleHeight = targetHeight.toSafeFloat() / originalHeight.toSafeFloat()
//    val matrix = Matrix().apply {
//        postScale(scaleWidth, scaleHeight)
//    }
//    return try {
//        // 生成缩放图片,并开启抗锯齿(filter=true)
//        val resultBitmap = Bitmap.createBitmap(this, 0, 0, originalWidth, originalHeight, matrix, true)
//        /**
//         * 只有当新 bitmap 与原 bitmap 不是同一个对象时才回收原 bitmap
//         * 当缩放比例为 1:1（目标尺寸与原图尺寸完全一致,如果传入的 targetWidth 等于 Bitmap 原始宽度、targetHeight 等于原始高度（比如原始 Bitmap 是 500x500，目标尺寸也是 500x500），就属于 “1:1 缩放）
//         * 系统对 Bitmap 进行了复用优化（虽然少见，但 Android 框架存在类似优化逻辑）
//         * 这时此时如果 resultBitmap === this 时，直接调用 recycle() 会导致：
//         * 新返回的 resultBitmap 也被回收，变成无效对象
//         * 后续使用该 Bitmap 会抛出异常（Canvas: trying to use a recycled bitmap）
//         */
//        if (resultBitmap !== this) {
//            safeRecycle()
//        }
//        resultBitmap
//    } catch (e: Exception) {
//        // 捕获可能的异常（如内存不足）
//        e.printStackTrace()
//        safeRecycle()
//        null
//    }
//}

/**
 * 按比例缩放 Bitmap
 * @param scale 缩放比例，必须大于 0
 * @param filter 是否启用抗锯齿，true 表示边缘更平滑
 * @return 缩放后的 Bitmap，若原 Bitmap 为空或参数无效则返回 null
 */
fun Bitmap?.scaleBitmap(scale: Float, filter: Boolean = true): Bitmap? {
    // 本身不为空且缩放值大于0
    if (this == null || scale <= 0) {
        return null
    }
    // 不创建、不回收，直接返回
    if (scale == 1f) {
        return this
    }
    // 计算缩放宽高
    val targetWidth = (width * scale).toInt()
    val targetHeight = (height * scale).toInt()
    // 开始缩放
    return scaleBitmap(targetWidth, targetHeight, filter)
}
//fun Bitmap?.scaleBitmap(scale: Float, filter: Boolean = false): Bitmap? {
//    // 本身不为空且缩放值大于0
//    if (this == null || scale <= 0) {
//        return null
//    }
//    // 不创建、不回收，直接返回
//    if (scale == 1f) {
//        return this
//    }
//    // 开始缩放
//    val matrix = Matrix().apply {
//        postScale(scale, scale)
//    }
//    return try {
//        val resultBitmap = Bitmap.createBitmap(this, 0, 0, width, height, matrix, filter)
//        if (resultBitmap !== this) {
//            safeRecycle()
//        }
//        resultBitmap
//    } catch (e: Exception) {
//        e.printStackTrace()
//        safeRecycle()
//        null
//    }
//}

/**
 * Bitmap 安全着色（不修改原图，返回新的着色 Bitmap）
 */
fun Bitmap?.tint(@ColorInt tintColor: Int): Bitmap? {
    this ?: return null
    // 创建一个和原图一样大的新 Bitmap 不污染原图
    val resultBitmap = createBitmap(width, height)
    val paint = Paint().apply {
        isAntiAlias = true
        colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
    }
    val canvas = Canvas(resultBitmap)
    // 把原图 + 颜色画上去
    canvas.drawBitmap(this, 0f, 0f, paint)
    // 本身回收
    safeRecycle()
    return resultBitmap
}

/**
 * 安全回收Bitmap的扩展函数
 * 1) 自己 new / 自己 decode 的图 → 自己负责回收
 * 比如：
 *   logoBit = decodeAsset(...)
 *   qrBit = 生成二维码 ()
 *   临时图
 *   画完 → 立刻回收
 * 2) 别人传给你的图 → 绝对不回收
 * 比如：
 *   函数参数 Bitmap
 *   扩展函数 this
 *   谁给你的，谁负责回收
 * 3) 最后返回出去的成品图 → 绝对不回收
 * 比如：
 *   shareBit
 *   合成好的图
 *   谁拿去用，谁最后回收
 * 4) 离线 Canvas（自己 new Canvas）
 *   drawBitmap 之后 立刻回收临时图 100% 安全
 * 5) View.onDraw 里的 Canvas
 *   绝对不回收任何图
 */
fun Bitmap?.safeRecycle() {
    this ?: return
    if (!isRecycled) {
        recycle()
    }
}

/**
 * 安全获取 Drawable
 */
fun Drawable?.orEmpty(): Drawable {
    return this ?: Color.TRANSPARENT.toDrawable()
}

/**
 * Android 系统在加载同一个图片资源（比如 R.drawable.ic_back）时，默认会共享同一个 Drawable 状态（ConstantState） 调用mutate() → 让这个 Drawable 脱离共享状态，变成独立实例
 * 1) 大多数时候，ImageView 会自动 mutate ()
 * 2) 设置染色时,嵌套 mutate() 避免出现极端情况
 */
fun Drawable?.tintWithMutate(@ColorInt tintColor: Int) {
    this ?: return
    mutate()
    setTint(tintColor)
}

/**
 * 根据目标宽高缩放 Drawable
 * @param context 上下文（用于创建 Drawable）
 * @param targetWidth 目标宽度（像素）
 * @param targetHeight 目标高度（像素，默认等于宽度）
 * @return 缩放后的 Drawable（原 Drawable 无法缩放时返回自身）
 */
fun Drawable.scaleToSize(context: Context, targetWidth: Int, targetHeight: Int = targetWidth): Drawable {
    // 校验参数有效性
    if (targetWidth <= 0 || targetHeight <= 0 || intrinsicWidth <= 0 || intrinsicHeight <= 0 || (targetWidth == intrinsicWidth && targetHeight == intrinsicHeight)) {
        return this
    }
    /**
     * 按指定宽高缩放 Drawable 安全获取Bitmap的扩展函数:
     * toBitmap() -> 会报错
     * toBitmapOrNull() -> 不报错
     */
    val sourceBitmap = toBitmapOrNull() ?: return this
    val matrix = Matrix()
    val scaleWidth = targetWidth.toSafeFloat() / intrinsicWidth.toSafeFloat()
    val scaleHeight = targetHeight.toSafeFloat() / intrinsicHeight.toSafeFloat()
    matrix.postScale(scaleWidth, scaleHeight)
    return try {
        val newBitmap = Bitmap.createBitmap(sourceBitmap, 0, 0, intrinsicWidth, intrinsicHeight, matrix, true)
        // 回收临时 Bitmap（注意：newBitmap 若与 sourceBitmap 是同一对象则不回收）
        if (newBitmap !== sourceBitmap) {
            sourceBitmap.safeRecycle()
        }
        // toDrawable() 每次都执行，表示"我要用这张图了"。而 if 判断负责的是"用完之后，有没有废弃的图需要清理"
        newBitmap.toDrawable(context.resources)
    } catch (e: Exception) {
        e.printStackTrace()
        // 异常时回收临时 Bitmap
        sourceBitmap.safeRecycle()
        // 失败时返回原 Drawable
        this
    }
}

/**
 * 获取 View 截图缓存 Bitmap
 * @param targetWidth 目标缩放宽，和 targetHeight 同时非空才执行缩放
 * @param targetHeight 目标缩放高，和 targetWidth 同时非空才执行缩放
 * @param needBg 是否填充白色背景；true → RGB_565（无透明，内存减半），false → ARGB_8888（保留透明通道）
 * @return 截图 Bitmap；View 为空 / 宽高无效 / 绘制异常 返回 null
 * 注意：View 需要完成 layout，width、height > 0；缩放时原图由 scaleBitmap 按需回收；不缩放时由调用方负责回收 bitmap
 */
fun View?.getBitmap(targetWidth: Int? = null, targetHeight: Int? = null, needBg: Boolean = true): Bitmap? {
    this ?: return null
    return try {
        if (width <= 0 || height <= 0) return null
        // RGB_565 格式（仅支持 RGB 三色，不支持透明，内存占用是 ARGB_8888 的一半）
        val config = if (needBg) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val screenshot = createBitmap(width, height, config)
        val canvas = Canvas(screenshot)
        if (needBg) canvas.drawColor(Color.WHITE)
        draw(canvas)
        if (targetWidth != null && targetHeight != null) {
            screenshot.scaleBitmap(targetWidth, targetHeight)
        } else {
            screenshot
        }
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/**
 * 当 measure 完后，并不会实际改变 View 的尺寸，需要调用 View.layout 方法去进行布局
 */
fun View.loadLayout(targetWidth: Int, targetHeight: Int = WRAP_CONTENT) {
    // 强制触发 View 测量（同步执行，不依赖系统回调）
    val widthSpec = View.MeasureSpec.makeMeasureSpec(targetWidth, View.MeasureSpec.EXACTLY)
    val heightSpec = if (targetHeight < 0) {
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    } else {
        View.MeasureSpec.makeMeasureSpec(targetHeight, View.MeasureSpec.EXACTLY)
    }
    measure(widthSpec, heightSpec)
    // 强制布局（确保 View 有位置和尺寸）
    if (measuredWidth <= 0 || measuredHeight <= 0) {
        throw IllegalStateException("View 测量失败，尺寸为 0")
    }
    layout(0, 0, measuredWidth, measuredHeight)
}

/**
 * 如果不设置 canvas 画布为白色，则生成透明
 */
fun View.loadBitmap(targetWidth: Int = measuredWidth, targetHeight: Int = measuredHeight, @ColorInt color: Int = Color.TRANSPARENT): Bitmap {
    // 创建与 View 测量后尺寸一致的 Bitmap（ARGB_8888 格式，保证画质）
    val bitmap = createBitmap(targetWidth, targetHeight)
    // 创建与 Bitmap 关联的 Canvas
    val canvas = Canvas(bitmap)
    // 绘制背景（避免透明背景，可根据需求修改颜色）
    canvas.drawColor(color)
    // 强制 View 布局到指定位置和尺寸
    layout(0, 0, width, height)
    // 将 View 绘制到 Canvas（此时 View 已完成布局，尺寸有效）
    draw(canvas)
    // 返回生成的 Bitmap
    return bitmap
}

/**
 * 画笔默认取中心点坐标，所以要除2
 * 1) 只有继承了当前画笔接口的类才能使用以下方法
 * 2) 使用示例代码
 * // 需保证当前获取的 Bit 不被外部持有
 * fun Bitmap.drawShareBit(info: BitmapInfo, refCode: String?): Bitmap {
 * val paint = Paint()
 * val canvasHeight = height + 170
 * val shareBit = Bitmap.createBitmap(width, canvasHeight, Bitmap.Config.RGB_565)
 * val canvas = Canvas(shareBit)
 * canvas.drawColor(Color.WHITE)
 * canvas.drawBitmap(this, 0f, 0f, paint)
 * // 底部logo
 * val logoBit = decodeAsset("share/img_order_share_logo.webp")
 * canvas.drawBitmap(logoBit, 30f, 812f, paint)
 * // 邀請碼標題
 * val refTitlePaint = getTextPaint(32f, R.color.inviteFriendTxt, fontId = R.font.font_bold)
 * val refTxt = string(R.string.orderShareRefCode)
 * val refWidth = refTitlePaint.measureText(refTxt)
 * refTitlePaint.drawTextLeft(29, 899, refTxt, canvas)
 * // 邀請碼
 * val refPaint = getTextPaint(32f, R.color.inviteFriendTxt, R.font.font_bold)
 * refPaint.drawTextLeft(refWidth + 29 + 15, 899, refCode.orNoData, canvas)
 * // 二維碼
 * val qrBit = QRCodeBuilder().content(string(R.string.orderShareQrUrl)).size(126).build()
 * canvas.drawBitmap(qrBit, 532f, 806f, paint)
 * // 各个 Bit 回收
 * logoBit.safeRecycle()
 * qrBit.safeRecycle()
 * safeRecycle()
 * // 返回整体 Bit
 * return shareBit
 * }
 */
interface PaintImpl {

    /**
     * 以左侧为基准点绘制对应文字
     * x:距左距离
     * y:距上距离
     */
    fun Paint.drawTextLeft(x: Number?, y: Number?, text: String, canvas: Canvas) {
        val (_, measureHeight) = measureSize(text)
        canvas.drawText(text, x.toSafeFloat(), (y.toSafeFloat() + measureHeight / 2), this)
    }

    /**
     * 以中心为基准点绘制对应文字
     * x:距左距离
     * y:距上距离
     */
    fun Paint.drawTextCenter(x: Number?, y: Number?, text: String, canvas: Canvas) {
        val (measureWidth, measureHeight) = measureSize(text)
        canvas.drawText(text, (x.toSafeFloat() - measureWidth / 2), (y.toSafeFloat() + measureHeight / 2), this)
    }

    /**
     * 测绘绘制文字宽高
     * first -> 宽
     * second -> 高
     */
    fun Paint.measureSize(text: String): Pair<Float, Float> {
        val measureWidth = measureText(text)
        val measureHeight = fontMetrics.bottom - fontMetrics.top
        return measureWidth to measureHeight
    }

    /**
     * text本身默认绘制是一行的，不会自动换行，使用此方法传入指定宽度换行
     * // 要绘制的长文字
     * val longText = "我是一段很长很长的文字，我会自动换行，不需要手动加\n，我会根据你给的宽度自动折行，超级方便！"
     * // 最大宽度（比如屏幕宽度 - 40）
     * val maxWidth = screenWidth - 40
     * // 开始绘制（直接调用你的方法）
     * paint.drawTextStatic(
     *     maxTextWidth = maxWidth,
     *     text = longText,
     *     canvas = canvas,
     *     dx = 20,        // 左边距
     *     dy = 20,        // 上边距
     *     spacingMult = 1f// 行间距
     * )
     */
    fun TextPaint.drawTextStatic(maxTextWidth: Number?, text: String, canvas: Canvas, dx: Number? = 0, dy: Number? = 0, spacingMult: Number? = 1f) {
//        val layout = StaticLayout(text, this, maxTextWidth.toSafeInt(), Layout.Alignment.ALIGN_NORMAL, spacingmult.toSafeFloat(), 0f, false)
        /**
         * spacingMult 是行间距的倍数，通常情况下填 1
         * spacingAdd 是行间距的额外增加值，通常情况下填 0
         */
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, this, maxTextWidth.toSafeInt())
            // 对齐方式
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            // 行间距
            .setLineSpacing(0f, spacingMult.toSafeFloat())
            // 包含文字边距
            .setIncludePad(true)
            // 开始构建
            .build()
        // StaticLayout 默认画在 Canva s的 (0,0) 点，如果需要调整位置只能在draw之前移Canvas的起始坐标
        canvas.save()
        canvas.translate(dx.toSafeFloat(), dy.toSafeFloat())
        layout.draw(canvas)
    }

    /**
     * 获取一个预设的文字画笔
     */
    fun getTextPaint(textSize: Float, @ColorInt color: Int = Color.WHITE, typeface: Typeface? = Typeface.DEFAULT): TextPaint {
        val paint = TextPaint()
        paint.isAntiAlias = true
        paint.textSize = textSize
        paint.color = color
        paint.typeface = typeface
        return paint
    }

    fun Context.getTextPaint(textSize: Float, @ColorRes colorRes: Int = R.color.textWhite, @FontRes fontRes: Int = -1): TextPaint {
        return getTextPaint(textSize, color(colorRes), if (-1 != fontRes) font(fontRes) else Typeface.DEFAULT)
    }

}