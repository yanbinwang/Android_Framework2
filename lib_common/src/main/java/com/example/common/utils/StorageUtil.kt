package com.example.common.utils

import com.example.common.config.Constants
import com.example.common.utils.helper.AccountHelper.getUserId
import com.example.framework.utils.function.value.convert
import com.example.framework.utils.function.value.isExternalStorageMounted
import com.example.framework.utils.logE
import java.io.File
import java.util.Date

/**
 * @description 多媒体工具类
 * @author yan
 */
object StorageUtil {
    /**
     * 默认用户文件保存位置
     */
    val STORAGE get() = "${Constants.APPLICATION_PATH}/Mobile Files"

    /**
     * 定义传入的枚举类型
     */
    enum class StorageType {
        IMAGE, VIDEO, AUDIO, SCREEN
    }

    /**
     * 获取对应文件类型的存储地址
     */
    @JvmStatic
    fun getOutputFile(mimeType: StorageType): File? {
        if (!isExternalStorageMounted()) {
            "未找到外部存储".logE()
            return null
        }
        // 根据类型在sd卡picture目录下建立对应app名称的对应类型文件
        val (pathname, suffix) = getStorageInfo(mimeType)
        // 先在包名目录下建立对应类型的文件夹，构建失败直接返回null
        val storageDir = File(pathname)
        if (!storageDir.exists()) {
            "开始创建文件目录\n地址:${storageDir.path}".logE()
            if (!storageDir.mkdirs()) {
                "创建文件目录失败".logE()
                return null
            }
        } else {
            "文件目录已创建\n地址:${storageDir.path}".logE()
        }
        return File("${storageDir.path}/${"yyyyMMdd_HHmmss".convert(Date())}.${suffix}")
    }

    /**
     * 获取输出文件的路径
     */
    @JvmStatic
    fun getStorageInfo(mimeType: StorageType): Pair<String, String> {
        return when (mimeType) {
            //拍照/抓拍
            StorageType.IMAGE -> getStoragePath("Image") to "jpg"
            //录像
            StorageType.VIDEO -> getStoragePath("Video") to "mp4"
            //录音
            StorageType.AUDIO -> getStoragePath("Audio") to "wav"
            //录屏
            StorageType.SCREEN -> getStoragePath("Screen") to "mp4"
        }
    }

    /**
     * 获取用户id命名的文件夹下的文件
     * "${Constants.APPLICATION_PATH}/Mobile Files/${getUserId()}"
     */
    @JvmStatic
    fun getStoragePath(fileName: String, needUserFolder: Boolean = true): String {
        return "${STORAGE}${if (needUserFolder) "/${getUserId()}" else ""}/${fileName}"
    }

}