package com.example.common.utils.builder

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat.JPEG
import android.graphics.Bitmap.CompressFormat.PNG
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import android.util.Patterns
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.MimeTypeMap
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL
import androidx.exifinterface.media.ExifInterface.ORIENTATION_FLIP_VERTICAL
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270
import androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90
import androidx.exifinterface.media.ExifInterface.ORIENTATION_TRANSPOSE
import androidx.exifinterface.media.ExifInterface.ORIENTATION_TRANSVERSE
import androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION
import com.example.common.R
import com.example.common.network.CommonApi
import com.example.common.utils.ScreenUtil.screenWidth
import com.example.common.utils.StorageUtil.getStoragePath
import com.example.common.utils.function.cacheImageExtension
import com.example.common.utils.function.deleteDirectory
import com.example.common.utils.function.getOrCreateDirectoryPath
import com.example.common.utils.function.isExists
import com.example.common.utils.function.isFileReadable
import com.example.common.utils.function.loadBitmap
import com.example.common.utils.function.loadLayout
import com.example.common.utils.function.pt
import com.example.common.utils.function.safeDelete
import com.example.common.utils.function.safeRecycle
import com.example.common.utils.function.scaleBitmap
import com.example.common.utils.function.string
import com.example.common.utils.function.suffix
import com.example.common.utils.function.toReadableFile
import com.example.framework.utils.WeakHandler
import com.example.framework.utils.function.value.DateFormat.CN_YMDHMS
import com.example.framework.utils.function.value.DateFormat.EN_YMDHMS
import com.example.framework.utils.function.value.convert
import com.example.framework.utils.function.value.currentTimeStamp
import com.example.framework.utils.function.value.safeGet
import com.example.framework.utils.function.value.toNewList
import com.example.framework.utils.function.value.toSafeFloat
import com.example.framework.utils.function.value.toSafeInt
import com.example.framework.utils.function.value.toSafeLong
import com.example.glide.ImageLoader
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import java.io.IOException
import java.io.PrintWriter
import java.io.RandomAccessFile
import java.io.StringWriter
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 存储图片保存 Bitmap
 * @param root 图片保存路径
 * @param fileName 图片名称（扣除jpg和png的后缀）
 * @param deleteDir 是否清除目录
 * @param format 图片类型
 * @param quality 压缩率
 */
suspend fun suspendingSaveBit(bitmap: Bitmap, root: String = getStoragePath("保存图片"), fileName: String = EN_YMDHMS.convert(Date()), deleteDir: Boolean = false, format: Bitmap.CompressFormat = JPEG, quality: Int = 100): String? {
    return withContext(IO) {
        // 存储目录文件
        val storeDir = File(root)
        // 先判断是否需要清空目录，再判断是否存在（不存在则创建）
        if (deleteDir) root.deleteDirectory()
        // 确保目录创建
        root.getOrCreateDirectoryPath()
        // 根据要保存的格式，返回对应后缀名 -> 安卓只支持以下三种
        val suffix = format.suffix()
        // 在目录文件夹下生成一个新的图片
        val file = File(storeDir, "${fileName}.${suffix}")
        // 开流开始写入
        file.outputStream().use { output ->
            // 如果是Bitmap.CompressFormat.PNG，无论quality为何值，压缩后图片文件大小都不会变化
            bitmap.compress(format, if (format != PNG) quality else 100, output)
            // 强制将 bitmap.compress() 写入缓冲区的数据立即刷到磁盘文件中
            output.flush()
            // 回收原图
            bitmap.safeRecycle()
        }
        // 返回生成的图片文件路径
        file.absolutePath
    }
}

/**
 * 存储绘制的 view -> 构建图片
 * 1) 如果直接写 100 而不是 100.pt 的话，是会直接 100 像素写死，但是内部字体宽度大小也是像素，整体兼容性上会不是很好，而写成 100.pt 后，会根据手机宽高做一定的转化
 * 2) 弹窗的 show() 是当前主线程消息，会优先执行，所以弹窗能正常弹出、转圈动画流畅
 * 3) View 操作被 post 到下一个消息队列，等弹窗渲染完成后再执行，即使耗时久，也不会让弹窗 “卡着不显示”
 * 4) 协程通过 deferred.await() 挂起等待结果，不会阻塞主线程其他操作
 *  val view = ViewTestBinding.bind(inflate(R.layout.view_test)).root
 *  view.measure(WRAP_CONTENT, WRAP_CONTENT) // 不传height的时候要加，高改为view.measuredHeight
 *  builder.saveViewJob(view, 100, 100, {
 *     showDialog()
 *  }, {
 *     hideDialog()
 *     insertImageResolver(File(it.orEmpty()))
 *  })
 */
suspend fun suspendingSaveView(view: View, targetWidth: Int = screenWidth, targetHeight: Int = WRAP_CONTENT, isScale: Boolean = false, @ColorInt color: Int = Color.TRANSPARENT): Bitmap? {
    // 切换到主线程执行所有View操作（避免线程问题）
    return withContext(Main.immediate) {
        withTimeoutOrNull(5000L) {
            try {
                // 强制触发View测量/强制布局（确保View有位置和尺寸）
                val mTargetHeight = if (targetHeight < 0) 0 else targetHeight
                if (isScale) {
                    view.loadLayout(targetWidth.pt, mTargetHeight.pt)
                    // 得到测绘后的值(如果是缩放会是pt后的值)
                    val measuredWidth = view.measuredWidth
                    val measuredHeight = view.measuredHeight
                    // 计算最终绘制尺寸（处理缩放）
                    val finalHeight = if (targetHeight < 0) {
                        // 计算缩放比例
                        val scaleRatio = targetWidth.toSafeFloat() / measuredWidth.toSafeFloat()
                        // 计算图片等比例放大后的高
                        (measuredHeight * scaleRatio).toSafeInt()
                    } else {
                        measuredHeight
                    }
                    // 根据原view大小绘制出bitmap
                    val screenBit = createBitmap(measuredWidth, finalHeight)
                    val canvas = Canvas(screenBit)
                    canvas.drawColor(color)
                    // View.draw()方法是必须在主线程执行
                    view.draw(canvas)
                    // 根据实际宽高缩放
                    withContext(IO) { screenBit.scaleBitmap(targetWidth, mTargetHeight) }
                } else {
                    // 直接计算最终需要的宽高（合并原 mTargetHeight 和 finalHeight 的逻辑）
                    val finalHeight = if (targetHeight < 0) {
                        // targetHeight<0（自适应），先临时布局获取原始比例
                        // 临时用 targetWidth 布局，获取 View 真实的宽高比例
                        view.loadLayout(targetWidth, 0) // 高度传0（UNSPECIFIED），让 View 自适应
                        val tempMeasuredWidth = view.measuredWidth
                        val tempMeasuredHeight = view.measuredHeight
                        // 按目标宽度计算自适应高度（保持原比例）
                        (tempMeasuredHeight.toSafeFloat() * targetWidth / tempMeasuredWidth.toSafeFloat()).toSafeInt()
                    } else {
                        // targetHeight>=0（固定高度），直接用目标高
                        targetHeight
                    }
                    // 仅执行1次布局（用最终确定的宽高，避免重复）
                    view.loadLayout(targetWidth, finalHeight)
                    // 校验布局结果（确保尺寸有效）
                    if (view.measuredWidth != targetWidth || view.measuredHeight != finalHeight) {
                        throw IllegalStateException("View布局尺寸与目标尺寸不匹配：实际(${view.measuredWidth}x${view.measuredHeight})，目标(${targetWidth}x${finalHeight})")
                    }
                    // 生成 Bitmap（直接用 View 布局后的尺寸，避免尺寸不匹配）
                    view.loadBitmap(targetWidth, finalHeight, color)
                }
            } catch (e: Exception) {
                throw e
            }
        }
    }
}

/**
 * 存储 pdf
 */
suspend fun suspendingSavePDF(file: File): List<String> {
    return withContext(IO) {
        if (!file.isFileReadable()) return@withContext emptyList()
        val pdfPathList = ArrayList<String>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (index in 0 until renderer.pageCount) {
                    suspendingSavePDF(renderer, index)?.takeIf {
                        it.isExists()
                    }?.let {
                        pdfPathList.add(it)
                    }
                }
            }
        }
        pdfPathList
    }
}

suspend fun suspendingSavePDF(file: File, index: Int = 0): String {
    return withContext(IO) {
        if (!file.isFileReadable()) throw IllegalStateException("PDF page render failed: invalid source file, file=$file, index=$index")
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                suspendingSavePDF(renderer, index)?.takeIf {
                    it.isExists()
                } ?: throw IllegalStateException("PDF page render failed: file=${file.name}, index=$index")
            }
        }
    }
}

private suspend fun suspendingSavePDF(renderer: PdfRenderer, index: Int = 0): String? {
    // 选择渲染哪一页的渲染数据
    return renderer.let {
        if (index > it.pageCount - 1) return null
        it.openPage(index).use { page ->
            val width = page.width
            val height = page.height
            val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
//            canvas.drawBitmap(bitmap, 0f, 0f, null)
            val rent = Rect(0, 0, width, height)
            page.render(bitmap, rent, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            suspendingSaveBit(bitmap)
        }
    }
}

/**
 * 文件通知相册刷新
 */
suspend fun suspendingInsertImageResolver(context: Context, file: File) {
    withContext(IO) {
        if (!file.isFileReadable()) return@withContext
        val contentResolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // 第一步：插入媒体库记录
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/*")
                // 相对于外部存储根目录（/storage/emulated/0/）的相对路径，专门给 MediaStore 用 (告诉媒体库这条记录对应的文件，归类到 Pictures/包名 下面)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + File.separator + context.packageName)
                // 标记为待处理，避免扫描中断
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val mediaUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues) ?: throw RuntimeException("mediaUri 获取失败")
            // 第二步：写入图片内容并取消待处理标记
            try {
                val outputStream = contentResolver.openOutputStream(mediaUri) ?: throw IOException("打开媒体库输出流失败")
                outputStream.use { output ->
                    file.inputStream().use { input ->
                        input.copyTo(output)
                    }
                }
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
//                val updatedRows = contentResolver.update(mediaUri, contentValues, null, null)
//                isMediaReady = updatedRows > 0
                contentResolver.update(mediaUri, contentValues, null, null)
            } catch (writeErr: Exception) {
                // 第三步：写入失败时删除临时记录
                try {
                    contentResolver.delete(mediaUri, null, null)
                } catch (deleteErr: Exception) {
                    /**
                     * 把清理失败作为抑制异常附加到原始写入异常上
                     * val cleanupFailed = ex.suppressedExceptions.isNotEmpty()
                     * if (cleanupFailed) {
                     *     // 上报：写入失败，并且回滚失败，可能遗留 pending 脏媒体记录
                     * } else {
                     *     // 普通写入失败，清理完成
                     * }
                     */
                    writeErr.addSuppressed(deleteErr)
                }
                throw writeErr
            }
        } else {
            MediaStore.Images.Media.insertImage(contentResolver, file.absolutePath, file.name, null)
            context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, "file://${file.path}".toUri()))
        }
    }
}

/**
 * 旋转图片 (修整部分图片方向不正常，取得一个新的图片文件)
 */
suspend fun suspendingDegreeImage(file: File, deleteDir: Boolean = false, format: Bitmap.CompressFormat = JPEG, quality: Int = 100, originalDegree: Int = -1): File {
    return withContext(IO) {
        // 不可读返回原文件
        if (!file.isFileReadable()) return@withContext file
        // 不传角度优先读取
        val degree = if (-1 == originalDegree) {
            getDegreeFromFile(file)
        } else {
            originalDegree
        }
        // 0 不需要旋转，返回原文件
        if (degree == 0) return@withContext file
        // 解码图片,解码失败返回原文件
        val originalBitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext file
        // 执行旋转
        val rotatedBitmap = try {
            // 应用旋转角度
            val matrix = Matrix().apply {
                postRotate(degree.toSafeFloat())
            }
            // 按原始尺寸旋转，第三个参数 true -> 保持图片抗锯齿（更清晰）
            Bitmap.createBitmap(originalBitmap, 0, 0, originalBitmap.width, originalBitmap.height, matrix, true)
        } catch (e: Exception) {
            // 旋转失败时返回原图（如内存不足）
            e.printStackTrace()
            originalBitmap
        }
        // 根据格式，返回对应后缀名 -> 安卓只支持以下三种
        val suffix = format.suffix()
        // 文件名：原图名 + "_rotated"（如 "photo.jpg" → "photo_rotated.jpg"）
        val rotatedFileName = "${file.nameWithoutExtension}_rotated.$suffix"
        val rotatedFile = File(file.parent ?: getStoragePath("保存图片"), rotatedFileName)
        // 保存旋转后的图片
        rotatedFile.outputStream().use { output ->
            // 如果是 PNG，无论 quality 为何值，压缩后图片文件大小都不会变化
            val actualQuality = if (format == PNG) 100 else quality
            rotatedBitmap.compress(format, actualQuality, output)
        }
        // 回收资源
        if (originalBitmap !== rotatedBitmap) {
            originalBitmap.safeRecycle()
        }
        rotatedBitmap.safeRecycle()
        // 删除原文件
        val success = rotatedFile.exists() && rotatedFile.length() > 0
        if (deleteDir && success) {
            file.safeDelete()
        }
        // 返回旋转文件
        if (success) {
            rotatedFile
        } else {
            file
        }
    }
}

/**
 * 读取图片的旋转角度:
 *  1) 使用手机相机拍摄照片时，相机会在图片文件（如 JPEG）中嵌入一组 Exif 元数据，其中包含拍摄时的设备方向、焦距、时间等信息
 *  2) 通过路径访问图片时，程序实际是在解析图片文件的二进制数据，从中提取出 Exif 区块中的Orientation值。这个值不是手机 “实时判断” 的，而是拍摄时就已经写入文件了
 *
 * 读不出角度的常见原因:
 *  1) 图片经过编辑、压缩或格式转换后，Exif 信息可能被清除
 *  2) 部分相机应用未规范写入Orientation标签
 *  3) 非相机拍摄的图片（如截图、网络图片）通常没有旋转角度信息
 *  4) Android 10 + 的文件权限限制，可能导致直接通过路径无法读取 Exif（需用输入流方式）
 */
private fun getDegreeFromFile(file: File): Int {
    return try {
        // 对于 Android Q 及以上版本，推荐使用 ExifInterface 的 InputStream 构造方法
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            file.inputStream().use { input ->
                getDegreeFromExif(ExifInterface(input))
            }
        } else {
            getDegreeFromExif(ExifInterface(file.absolutePath))
        }
    } catch (e: Exception) {
        // 输出异常以便调试
        e.printStackTrace()
        0
    }
}

/**
 * 从 ExifInterface 中解析旋转角度
 */
private fun getDegreeFromExif(exif: ExifInterface): Int {
    val orientation = exif.getAttributeInt(TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
    return when (orientation) {
        ORIENTATION_ROTATE_90 -> 90
        ORIENTATION_ROTATE_180 -> 180
        ORIENTATION_ROTATE_270 -> 270
        // 水平翻转无需旋转
        ORIENTATION_FLIP_HORIZONTAL -> 0
        // 转置等效 90 度
        ORIENTATION_TRANSPOSE -> 90
        // 垂直翻转等效 180 度
        ORIENTATION_FLIP_VERTICAL -> 180
        // 反转置等效 270 度
        ORIENTATION_TRANSVERSE -> 270
        // 其他情况默认不需要旋转
        else -> 0
    }
}

/**
 * 存储网络路径图片 (下载 url)
 */
suspend fun suspendingDownloadImage(context: Context, imageUrl: String, parentPath: String = getStoragePath("保存图片"), deleteDir: Boolean = false): String {
    return withContext(IO) {
        // 存储目录文件
        val storeDir = File(parentPath)
        // 先判断是否需要清空目录，再判断是否存在
        if (deleteDir) parentPath.deleteDirectory()
        // 确保目录创建
        parentPath.getOrCreateDirectoryPath()
        // 开启 Glide 下载
        val cacheFile = suspendingGlideDownload(context, imageUrl)
        // 后缀从 URL 拿，不依赖 cacheFile
        val ext = cacheFile.cacheImageExtension() ?: "jpg"
        val safeName = "${cacheFile.nameWithoutExtension}_${EN_YMDHMS.convert(Date())}.${ext}"
        val targetFile = File(storeDir, safeName)
        // 覆盖保存文件
        cacheFile.copyTo(targetFile, true)
        // 返回绝对路径
        targetFile.absolutePath
    }
}

private suspend fun suspendingGlideDownload(context: Context, imageUrl: String) = suspendCancellableCoroutine {
    ImageLoader.instance.downloadImage(context, imageUrl) { file ->
        if (null == file || !file.exists()) {
            it.resumeWithException(RuntimeException("下载失败"))
        } else {
            it.resume(file)
        }
    }
}

/**
 * 通过 Uri 解析文件后缀 (优先从 DISPLAY_NAME 提取；提取失败再由 MIME 映射后缀；两层都失败返回空串)
 * @param context 建议 ApplicationContext
 * @param uri 目标 uri（MediaStore / content 类）
 * @return 带点的后缀，如 ".jpg"，解析失败返回 ""
 */
suspend fun suspendingFileSuffix(context: Context, uri: Uri): String {
    return withContext(IO) {
        val resolver = context.contentResolver
        // 第一层：从媒体库 DISPLAY_NAME 中提取原始后缀
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                // IMG_20261223.jpg
                val displayName = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME))
                // 非空及长度校验，避免索引越界
                if (!displayName.isNullOrEmpty() && displayName.length > 1 && displayName.contains(".")) {
                    // 查找最后一个 "." 下标
                    val lastDotIndex = displayName.lastIndexOf(".")
                    // 确保后缀不是文件名的第一个字符（避免".filename"这种非法格式）
                    if (lastDotIndex > 0 && lastDotIndex < displayName.length - 1) {
                        // 获取文件后缀
                        return@withContext displayName.substring(lastDotIndex)
                    }
                }
            }
        }
        // 第二层：MIME 映射 + 图片文件头校验
        val mimeType = resolver.getType(uri) ?: return@withContext ""
        // 非图片文件：通用 MIME 类型映射，返回真实后缀，不兜底为图片格式
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: return@withContext ""
        // 拼接文件后缀
        return@withContext ".${extension.lowercase()}"
    }
}

/**
 * 下载文件到指定目录 (该函数会在 IO 协程中执行下载，并通过节流机制（约60ms/次）在主线程回调进度。下载前会自动清除目标目录下的所有已有文件)
 * @param downloadUrl 可下载的链接，需符合 WEB_URL 正则格式
 * @param parentPath 文件下载的父目录路径（下载前会清空该目录下所有文件）
 * @param fileName 包含后缀名的完整文件名，例如 "abc.txt"
 * @param listener 下载进度回调，参数 progress 取值范围 0-100，默认空实现
 * @return 下载成功返回文件的绝对路径；若下载流异常或中断可能返回 null
 * @throws RuntimeException 当 [downloadUrl] 不符合合法 URL 格式时抛出
 */
suspend fun suspendingFileDownload(downloadUrl: String, parentPath: String, fileName: String, listener: (progress: Int) -> Unit = {}): String? {
    // 开启一个获取下载对象的协程，监听中如果对象未获取到，则中断协程并且完成这一次下载
    return withContext(IO) {
        if (!Patterns.WEB_URL.matcher(downloadUrl).matches()) throw RuntimeException(string(R.string.linkError))
        // 清除目录下的所有文件
        parentPath.deleteDirectory()
        // 创建一个安装的文件，开启io协程写入
        val file = File(parentPath.getOrCreateDirectoryPath(), fileName)
        // 前置提交时间
        var lastEmitTime = 0L
        // Retrofit2 下载，返回 okhttp3.ResponseBody 对象
        val body = CommonApi.downloadInstance.getDownloadApi(downloadUrl)
        val total = body.contentLength()
        val buf = ByteArray(2048)
        body.byteStream().use { input ->
            file.outputStream().use { output ->
                var len: Int
                var sum = 0L
                while (((input.read(buf)).also { len = it }) != -1) {
                    output.write(buf, 0, len)
                    sum += len.toSafeLong()
                    // 节流 + 切线程 绑定在一起，只有满足条件才切
                    val now = System.currentTimeMillis()
                    // 最多 60ms 刷新一次（≈16fps）
                    if (now - lastEmitTime >= 60) {
                        lastEmitTime = now
                        val progress = (sum * 1.0f / total * 100).toSafeInt()
                        withContext(Main) {
                            listener.invoke(progress)
                        }
                    }
                }
                output.flush()
                // 确保调用方一定能收到 100%
                val finalProgress = if (total > 0) {
                    (sum * 1.0f / total * 100).toSafeInt()
                } else {
                    // contentLength 为 -1 时视为已完成
                    100
                }
                withContext(Main) {
                    listener.invoke(finalProgress)
                }
                file.path
            }
        }
    }
}

/**
 * 压缩单个/多个文件或目录到指定 ZIP 路径
 * @param sourcePath/sourcePaths 源文件或目录路径/列表，全部源必须存在且可读
 * @param zipPath 目标 ZIP 文件的完整路径（含文件名及 .zip 后缀），例如 "/storage/emulated/0/backup/archive.zip"
 * @param onBytesRead 压缩进度回调，参数分别为已处理字节数和总字节数；默认 null 不回调。回调已在主线程触发，可直接更新 UI，无需手动切换线程
 * @return 生成的 ZIP 文件绝对路径
 * @throws IOException 源不存在/不可读、旧 ZIP 删除失败、输出父目录准备失败时抛出
 */
private val mainWeakHandler by lazy { WeakHandler(Looper.getMainLooper()) }

suspend fun suspendingFileZip(sourcePath: String, zipPath: String, onBytesRead: ((processedBytes: Long, totalBytes: Long) -> Unit)? = null): String {
    return suspendingFileZip(listOf(sourcePath), zipPath, onBytesRead)
}

suspend fun suspendingFileZip(sourcePaths: List<String>, zipPath: String, onBytesRead: ((processedBytes: Long, totalBytes: Long) -> Unit)? = null): String {
    return withContext(IO) {
        // 校验所有源文件可读
        val sourceFiles = sourcePaths.toNewList { File(it) }
        sourceFiles.forEach {
            if (!it.exists() || !it.canRead()) {
                throw IOException("压缩源未创建或不可读: $it")
            }
        }
        // 创建 ZIP 文件所在的目录，而不是 ZIP 文件本身
        val zipFile = File(zipPath)
        // 检查 ZIP 文件是否已存在，如果存在则删除，确保压缩文件的唯一性
        if (zipFile.exists()) {
            if (!zipFile.delete()) throw IOException("无法删除已存在的 ZIP 文件: $zipPath")
        }
        // 创建 ZIP 文件目录
        val directoryFile = zipFile.parentFile ?: throw IOException("文件目录获取失败 ZIP 文件: $zipPath ")
        if (!directoryFile.exists()) {
            if (!directoryFile.mkdirs()) throw IOException("文件目录创建失败 ZIP 文件: $zipPath")
        }
        // 预计算总大小 & 已处理字节计数器
        val totalBytes = sourceFiles.sumOf { file ->
            file.walk().filter {
                it.isFile
            }.sumOf {
                it.length()
            }
        }
        // 压缩带有压缩精度回调
        var lastEmitTime = 0L
        var processedBytes = 0L
        addToZip(sourceFiles, zipPath) { delta ->
            processedBytes += delta
            val now = System.currentTimeMillis()
            if (now - lastEmitTime >= 60) {
                lastEmitTime = now
                mainWeakHandler.post {
                    onBytesRead?.invoke(processedBytes, totalBytes)
                }
            }
        }
        // 压缩结束后无条件补发最终进度，确保调用方一定能收到完成信号
        mainWeakHandler.post {
            onBytesRead?.invoke(processedBytes, totalBytes)
        }
        // 执行完毕返回 ZIP 文件路径
        zipPath
    }
}

/**
 * 把一组 File（文件/目录）全部打包写入 ZIP
 * @param sourceFiles 待打包的源列表，已经提前校验存在、可读
 * @param zipPath 输出 zip 本地路径
 * @param onBytesRead 字节增量回调，用于进度累加
 */
private fun addToZip(sourceFiles: List<File>, zipPath: String, onBytesRead: (Long) -> Unit) {
    // 构建 ZipOutputStream，use 保证流最终自动关闭
    ZipOutputStream(FileOutputStream(zipPath)).use { zipOut ->
        // 遍历每一个顶层源
        sourceFiles.forEach { file ->
            if (file.isFile) {
                // 顶层是文件：直接添加，内部 entry 名称就用文件名
                addFileToZip(file, file.name, zipOut, onBytesRead)
            } else if (file.isDirectory) {
                // 顶层是目录：交给递归目录方法，parentPath 传空字符串，代表这是第一层
                addDirectoryToZip(file, "", zipOut, onBytesRead)
            }
        }
    }
}

/**
 * 将单个文件写入 ZIP 输出流
 * @param file 本地源文件
 * @param entryName 文件在 zip 包内部的相对路径名称
 * @param zipOut ZIP 输出流
 * @param onBytesRead 上报本次写入的字节增量，用于进度计算
 */
private fun addFileToZip(file: File, entryName: String, zipOut: ZipOutputStream, onBytesRead: (Long) -> Unit) {
    // 打开文件输入流，use 保证流结束自动 close
    file.inputStream().use { input ->
        // 新建一个 ZIP 条目，名称就是包内路径
        zipOut.putNextEntry(ZipEntry(entryName))
        // 4KB 缓冲区，分批读写，避免一次性加载大文件
        val buffer = ByteArray(4096)
        var length: Int
        // 读入缓冲区，把读到的长度赋值给 length；大于 0 代表还有数据
        while (input.read(buffer).also { length = it } > 0) {
            // 把读到的这一段写入 ZIP 流
            zipOut.write(buffer, 0, length)
            // 上报本次读到的字节数，累加给进度
            onBytesRead(length.toLong())
        }
        // 当前这个文件条目写完，关闭 entry，准备下一个文件/目录
        zipOut.closeEntry()
    }
}

/**
 * 递归将目录以及它下面所有子文件、子目录写入 ZipOutputStream
 * @param directoryFile 当前要处理的目录
 * @param parentPath 上一级在 zip 内部的相对路径（用来拼接 entry 名字）
 * @param zipOut 输出流
 * @param onBytesRead 上报本次写入的字节增量，用于进度统计
 */
private fun addDirectoryToZip(directoryFile: File, parentPath: String, zipOut: ZipOutputStream, onBytesRead: (Long) -> Unit) {
    // 拼接这个目录在 ZIP 包内的相对路径，parentPath 为空代表这是第一层目录，直接用目录名；否则拼接成 a/b/c 这种形式
    val entryPath = if (parentPath.isEmpty()) directoryFile.name else "$parentPath/${directoryFile.name}"
    // 写入目录条目，zip 规范目录 entry 末尾必须带 `/` (保证解压后这个文件夹存在，即使它是空目录)
    zipOut.putNextEntry(ZipEntry("$entryPath/"))
    // 目录条目本身没有文件数据，写完 entry 立刻关闭
    zipOut.closeEntry()
    /**
     * 递归处理子文件和子目录 (listFiles() 获取当前目录下直接子项（文件、子文件夹）)
     * 1) 返回 null：读取目录失败（权限、特殊目录等），?.forEach 直接跳过，不抛异常
     * 2) 返回空数组：代表空目录，forEach 不执行，到此结束，目录条目已经保留
     */
    directoryFile.listFiles()?.forEach { file ->
        if (file.isFile) {
            // 普通文件：加入 ZIP，拼接好内部路径
            addFileToZip(file, "$entryPath/${file.name}", zipOut, onBytesRead)
        } else if (file.isDirectory) {
            // 子文件夹：递归进入本函数，继续处理这个子目录
            addDirectoryToZip(file, entryPath, zipOut, onBytesRead)
        }
    }
}

/**
 * 文件分片
 */
suspend fun suspendingFileSplit(sourcePath: String?, cutSize: Long): List<String> {
    return withContext(IO) {
        val file = sourcePath.toReadableFile() ?: return@withContext emptyList()
        splitFileToTmp(file, cutSize)
    }
}

/**
 * 将文件按指定大小分割为多个临时分片文件
 * @param chunkSize 分割文件的大小
 * @return 有序的分片文件绝对路径列表；若文件为空或无效则返回空列表
 */
private fun splitFileToTmp(file: File, chunkSize: Long): List<String> {
    // 分割文件总大小
    val fileLength = file.length()
    // 长度校验
    if (fileLength <= 0L) return emptyList()
    // 向上取整计算总分片数
    val numChunks = if (fileLength.mod(chunkSize) == 0L) {
        fileLength.div(chunkSize)
    } else {
        fileLength.div(chunkSize).plus(1)
    }.toSafeInt()
    // 获取目标文件,预分配文件所占的空间,在磁盘中创建一个指定大小的文件(r:只读)
    val splitPaths = ArrayList<String>()
    RandomAccessFile(file, "r").use { accessFile ->
        // 文件的总大小
        val totalLength = accessFile.length()
        // 文件切片后每片的最大大小
        val avgChunkSize = totalLength / numChunks
        // 初始化偏移量
        var currentOffset = 0L
        // 开始切片
        for (i in 0 until numChunks - 1) {
            val begin = currentOffset
            val end = (i + 1) * avgChunkSize
            val (tmpFilePath, nextOffset) = writeFileToTmp(file.absolutePath, i, begin, end)
            currentOffset = nextOffset
            splitPaths.add(tmpFilePath)
        }
        // 剩余部分（若存在）
        if (totalLength - currentOffset > 0) {
            splitPaths.add(writeFileToTmp(file.absolutePath, numChunks - 1, currentOffset, totalLength).first)
        }
        // 确保返回的集合中不包含空路径
        for (i in splitPaths.indices.reversed()) {
            if (splitPaths.safeGet(i).isNullOrEmpty()) {
                splitPaths.removeAt(i)
            }
        }
    }
    return splitPaths
}

/**
 * 创建并写入临时分片文件
 * @param filePath 源文件地址
 * @param index    分片序号
 * @param begin    起始字节偏移（包含）
 * @param end      结束字节偏移（不包含）
 * @return first: 分片文件绝对路径 second: 写入完成后的实际文件指针位置
 */
private fun writeFileToTmp(filePath: String, index: Int, begin: Long, end: Long): Pair<String, Long> {
    // 源文件
    val sourceFile = File(filePath)
//    // 定义一个可读，可写的文件并且后缀名为.tmp的二进制文件
//    val tmpFile = File("${sourceFile.parent}/${sourceFile.nameWithoutExtension}_${index}.tmp")
    val baseFileName = sourceFile.nameWithoutExtension
    // 本地文件存储路径，例如/storage/emulated/0/oss/文件名_record
    val recordDirectory = "${sourceFile.parent}/${baseFileName}_record"
    // 定义一个可读，可写的文件并且后缀名为.tmp的二进制文件->多一个文件夹，好管理对应文件的tmp
    val tmpFile = File("${recordDirectory}/${baseFileName}_${index}.tmp")
    // 如果不存在，则创建一个或继续写入
    return RandomAccessFile(tmpFile, "rw").use { output ->
        RandomAccessFile(sourceFile, "r").use { input ->
            // 申明具体每一文件的字节数组
            val buffer = ByteArray(1024)
            var bytesRead: Int
            // 从指定位置读取文件字节流
            input.seek(begin)
            // 判断文件流读取的边界，从指定每一份文件的范围，写入不同的文件
            while (input.read(buffer).also { bytesRead = it } != -1 && input.filePointer <= end) {
                output.write(buffer, 0, bytesRead)
            }
            // 关闭输入输出流,赋值
            tmpFile.absolutePath to input.filePointer
        }
    }
}

/**
 * 读取文件到文本（文本找不到文件或读取错返回 null）
 * kt 中对 File 类做了 readText 扩展，但是实现相当于将每行文本塞入 list 集合再从集合中读取，此项操作比较吃内存，官方注释也不推荐读取 2G 以上的文件，所以使用 java 的方法
 */
suspend fun suspendingFileRead(sourcePath: String?): String {
    return withContext(IO) {
        val file = sourcePath.toReadableFile() ?: return@withContext ""
        file.bufferedReader().use { reader ->
            val stringBuilder = StringBuilder()
            var str: String?
            while (reader.readLine().also { str = it } != null) stringBuilder.append(str)
            stringBuilder.toString()
        }
    }
}

/**
 * 复制文件 (将当前文件拷贝一份到目标路径)
 */
suspend fun suspendingFileCopy(sourcePath: String?, destPath: String) {
    withContext(IO) {
        val sourceFile = sourcePath.toReadableFile() ?: return@withContext
        sourceFile.inputStream().channel.use { sourceChannel ->
            File(destPath).outputStream().channel.use { destChannel ->
                var position = 0L
                val size = sourceChannel.size()
                // 循环传输，直到所有字节都写完
                while (position < size) {
                    val transferred = destChannel.transferFrom(sourceChannel, position, size - position)
                    // 防御性编程：如果底层返回0且未传完，跳出防止死循环
                    if (transferred <= 0L) break
                    position += transferred
                }
            }
        }
    }
}

/**
 * 获取文件 base64 值
 */
suspend fun suspendingFileBase64(sourcePath: String?): String {
    return withContext(IO) {
        val file = sourcePath.toReadableFile() ?: return@withContext ""
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }
}

/**
 * 获取文件 hash 值
 * 满足 64 位哈希，不足则前位补0
 */
suspend fun suspendingFileHash(sourcePath: String?): String {
    return withContext(IO) {
        val file = sourcePath.toReadableFile() ?: return@withContext ""
        file.inputStream().use { input ->
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1024)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                sha.update(buffer, 0, bytesRead)
            }
            BigInteger(1, sha.digest()).toString(16).padStart(64, '0')
        }
    }
}

// <editor-fold defaultstate="collapsed" desc="崩溃日志">
/**
 * 生成崩溃日志内容 crash/CrashReporter
 */
fun buildCrashContent(throwable: Throwable, thread: Pair<String, Long> = Thread.currentThread().let { it.name to (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) it.threadId() else it.id) }): String {
    // 写入异常信息
    val exceptionInfo = try {
        StringWriter().use { sw ->
            PrintWriter(sw).use { pw ->
                throwable.printStackTrace(pw)
            }
            sw.toString()
        }
    } catch (e: Throwable) {
        // printStackTrace 失败时的降级方案
        "${throwable.javaClass.name}: ${throwable.message}\n(堆栈打印失败: ${e.message})"
    }
    // 构建日志内容（包含设备信息和异常信息）
    val (threadName, threadId) = thread
    return buildString {
        append("===== 崩溃时间: $currentTimeStamp =====\n")
        append("设备型号: ${Build.MODEL}\n")
        append("系统版本: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        append("崩溃线程: ${threadName} (id: ${threadId})\n")
        append("===== 异常信息 =====\n")
        append(exceptionInfo)
        append("\n===== 日志结束 =====\n\n")
    }
}

/**
 * 保存崩溃日志到本地文件
 */
fun writeCrashReport(logContent: String) {
    try {
        // 获取存储路径（优先使用应用内部存储，避免权限问题）
        val logDir = File(getStoragePath("崩溃日志", false))
        if (!logDir.exists()) {
            logDir.mkdirs()
        }
        // 日志文件名（以时间命名）
        val fileName = "crash_${CN_YMDHMS.convert(currentTimeStamp)}.txt"
        val logFile = File(logDir, fileName)
        // 写入日志
        FileWriter(logFile, true).use { writer ->
            writer.write(logContent)
            writer.flush()
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

/**
 * 获取到所有存储崩溃日志的文件集合
 */
fun fetchCrashFiles(logDirPath: String? = getStoragePath("崩溃日志", false)): List<File> {
    // 路径为空直接返回空列表
    logDirPath ?: return emptyList()
    // 验证目录是否存在
    val logDir = File(logDirPath)
    // 目录不存在/不是目录：尝试创建目录（后续可能需要写入日志），返回空列表
    if (!logDir.exists()) {
        logDir.mkdirs()
        return emptyList()
    }
    if (!logDir.isDirectory) {
        return emptyList()
    }
    /**
     * 筛选逻辑优化
     * 1) 仅保留 txt 文件
     * 2) 过滤空文件/全空白文件（自动删除）
     * 3) 按修改时间升序排序（优先上传旧日志）
     */
    return logDir.listFiles { file ->
        file.isFile && file.name.endsWith(".txt", ignoreCase = true) && isNonEmptyFile(file)
    }?.sortedBy { it.lastModified() } ?: emptyList()
}

/**
 * 检测文件是否为有效日志文件（非空+有实际内容）
 * @return true：文件非空且有有效内容；false：空文件（直接删除）
 */
private fun isNonEmptyFile(file: File): Boolean {
    // 快速校验文件大小（0字节直接删除）
    if (file.length() == 0L) {
        file.safeDelete()
        return false
    }
    // 校验是否有非空白内容（避免全是空格/换行的无效文件）
    return try {
        // 流式读取，仅判断是否存在非空白行，不加载全部内容（优化内存）
        file.bufferedReader().use { reader ->
            // 最多读取前10行，避免超大空白文件耗时读取
            val hasValidContent = reader.lineSequence()
                .take(10)
                .any { line -> line.isNotBlank() }
            if (!hasValidContent) {
                file.safeDelete()
            }
            hasValidContent
        }
    } catch (e: IOException) {
        // 文件读取异常（如损坏、权限不足），视为无效文件
        e.printStackTrace()
        file.safeDelete()
        false
    } catch (e: SecurityException) {
        // 捕获权限异常（Android 13+ 分区存储场景）
        e.printStackTrace()
        false
    }
}
// </editor-fold>