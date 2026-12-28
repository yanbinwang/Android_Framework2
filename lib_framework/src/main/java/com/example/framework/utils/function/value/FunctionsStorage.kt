package com.example.framework.utils.function.value

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs

//------------------------------------外部存储工具类------------------------------------
/**
 * https://blog.csdn.net/qq_24580361/article/details/99958688
 * 1) 共享外部存储根目录，路径通常为 /storage/emulated/0
 * 代码实例：Environment.getExternalStorageDirectory()
 *  (1) 该 API 在 API 29 标记废弃；Android 10+ 不再推荐直接使用根目录。官方推荐 getExternalFilesDir() / getExternalCacheDir() 这类应用专属目录
 *  (2) 根目录下【非应用专属】的文件：卸载 App 不会自动删除；
 *    根目录下本 App 的专属子目录（Android/data/包名）：卸载 App 会被清除
 *
 * 2) 外部缓存目录：/storage/emulated/0/Android/data/packagename/cache
 * 代码实例：getExternalCacheDir()
 *  (1) packagename 为应用包名
 *  (2) 只要设备存在可用外部存储分区即可获取，不再依赖“虚拟 SD 卡”概念；返回值可为 null，建议判空
 *  (3) 读写该目录本身不需要 READ_EXTERNAL_STORAGE / WRITE_EXTERNAL_STORAGE 权限
 *  (4) 在文件管理器中可以看到；卸载 App 时，该目录会被系统自动清除
 *
 * 3) 外部文件目录：/storage/emulated/0/Android/data/packagename/files
 * 代码实例：getExternalFilesDir(null)
 *  (1) packagename 为应用包名
 *  (2) 设备存在可用外部存储分区即可获取，不限于虚拟存储；返回值可为 null，建议判空校验
 *  (3) 读写该 App 专属目录本身不需要 READ_EXTERNAL_STORAGE / WRITE_EXTERNAL_STORAGE 权限
 *  (4) App 自身可以访问；Android 11 起普通第三方文件管理器默认无法直接浏览 Android/data；卸载 App 时该目录自动清除
 *
 * 4) 应用内部存储私有目录
 *   Environment.getDataDirectory()：返回 /data，是内部存储的系统根目录，不是应用私有目录
 *   context.getDataDir()：返回 /data/data/packagename，当前 App 的私有数据根目录
 *  (1) 位于设备内部存储，存放 App 私有数据、数据库等
 *  (2) 默认仅本应用可访问；卸载 App 时，该目录由系统自动删除
 *
 * 5) 应用内部缓存目录：/data/data/packagename/cache
 * 代码实例：context.getCacheDir()
 *  (1) 访问该目录不需要存储权限
 *  (2) 属于 App 私有目录，普通应用无法直接浏览；root 后可以查看；清除应用数据、卸载 App 时该目录会被系统清空
 *
 * 6) 应用内部文件目录：/data/data/packagename/files
 * 代码实例：context.getFilesDir()
 *  (1) 访问该目录不需要存储权限
 *  (2) 属于 App 私有目录，其他应用无法直接访问；root 后可以查看；清除应用数据、卸载 App 时该目录会被系统清空
 *
 * 备注：
 *  2、getExternalCacheDir() / 3、getExternalFilesDir()：
 *   (1) 获取路径本身不需要权限；读写返回的这个 App 专属目录，同样不需要 READ_EXTERNAL_STORAGE / WRITE_EXTERNAL_STORAGE
 *   (2) 方法返回值可能为 null，代表当前外部存储不可用，使用前建议判空；不再强制依赖旧的“SD 卡挂载判断”
 *  注意：权限限制针对的是【共享公共存储区域】，不是 App 自己的外部专属目录
 */

/**
 * 共享外部存储已挂载
 * 注意：不等于 App 私有目录一定可用；仅代表外部存储分区挂载状态
 */
fun isExternalStorageMounted(): Boolean {
    return Environment.MEDIA_MOUNTED == Environment.getExternalStorageState()
}

/**
 * 获取外部存储路径（原始路径：File 构造时传入的 path 值）
 * Android Q+：返回应用专属外部 files 目录，读写该目录无需存储权限
 * Android Q 以下（>=23）：返回共享外部存储根目录（API 已废弃，仅兼容旧设备）
 * 注意：拿到路径不等于拥有读写权限
 *  1) 根目录下的公共共享文件：读写需要存储危险权限
 *  2) 根目录下属于本 App 的专属子目录：自 Android 4.4 起读写无需存储权限
 * @return 路径字符串，获取失败返回 null
 */
fun Context.getExternalStoragePath(): String? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        getExternalFilesDir(null)?.path
    } else {
        Environment.getExternalStorageDirectory().path
    }
}

/**
 * 获取外部存储路径（绝对形式：保证为完整解析后的绝对路径）
 * Android Q+：返回应用专属外部 files 目录，读写该目录无需存储权限
 * Android Q 以下（>=23）：返回共享外部存储根目录（API 已废弃，仅兼容旧设备）
 * 注意：拿到路径不等于拥有读写权限
 *  1) 根目录下的公共共享文件：读写需要存储危险权限
 *  2) 根目录下属于本 App 的专属子目录：自 Android 4.4 起读写无需存储权限
 * @return 路径字符串，获取失败返回 null
 */
fun Context.getExternalStorageAbsolutePath(): String? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        getExternalFilesDir(null)?.absolutePath
    } else {
        Environment.getExternalStorageDirectory().absolutePath
    }
}

/**
 * 获取外部存储分区 StatFs
 * 注意：返回的是整个存储分区统计信息，不是当前 App 单独可用配额
 * @return 成功返回 StatFs；路径获取失败、StatFs 构造异常时返回 null，异常会打印堆栈
 */
fun Context.getExternalStorageStatFs(): StatFs? {
    val path = getExternalStorageAbsolutePath() ?: return null
    return try {
        StatFs(path)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/**
 * 获取外部存储分区总容量
 * 注意：是整个存储分区总容量，不是 App 独享配额
 * @return 总容量，单位 MB
 */
fun Context.getExternalStorageTotalCapacity(): Long {
    val statFs = getExternalStorageStatFs() ?: return 0L
    val blockCount = statFs.blockCountLong
    val blockSize = statFs.blockSizeLong
    return (blockCount * blockSize) / 1024L / 1024L
}

/**
 * 获取外部存储分区可用容量
 * 注意：是整个存储分区可用空间，不是 App 独享配额
 * @return 可用容量，单位 MB
 */
fun Context.getExternalStorageAvailableCapacity(): Long {
    val statFs = getExternalStorageStatFs() ?: return 0L
    val availableBlocks = statFs.availableBlocksLong
    val blockSize = statFs.blockSizeLong
    return (availableBlocks * blockSize) / 1024L / 1024L
}

/**
 * 获取外部存储分区已用容量
 * 注意：是整个存储分区已用空间，不是 App 单独占用大小
 * @return 已用容量，单位 MB
 */
fun Context.getExternalStorageUsedCapacity(): Long {
    return getExternalStorageTotalCapacity() - getExternalStorageAvailableCapacity()
}

/**
 * 校验外部存储剩余空间是否满足需求
 * 注意：校验的是整个分区可用空间，不是 App 专属配额；实际写入还会有少量额外开销
 * @param requiredSpace 需要的空间，单位 MB，默认 1024MB（1GB）
 * @return true 空间充足
 */
fun Context.isExternalStorageSpaceEnough(requiredSpace: Long = 1024): Boolean {
    return getExternalStorageAvailableCapacity() >= requiredSpace
}