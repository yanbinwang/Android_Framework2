package com.example.thirdparty.media.utils

import android.annotation.SuppressLint
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaActionSound
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.common.network.repository.requestAffair
import com.example.common.network.repository.withHandling
import com.example.common.utils.StorageUtil
import com.example.common.utils.StorageUtil.StorageType.IMAGE
import com.example.common.utils.StorageUtil.StorageType.VIDEO
import com.example.common.utils.builder.suspendingInsertImageResolver
import com.example.common.utils.builder.toast
import com.example.framework.utils.function.doOnReceiver
import com.example.framework.utils.function.value.orFalse
import com.example.thirdparty.R
import com.example.thirdparty.media.service.receiver.KeyEventReceiver
import com.otaliastudios.cameraview.CameraListener
import com.otaliastudios.cameraview.CameraView
import com.otaliastudios.cameraview.PictureResult
import com.otaliastudios.cameraview.VideoResult
import com.otaliastudios.cameraview.controls.Audio
import com.otaliastudios.cameraview.controls.Engine
import com.otaliastudios.cameraview.controls.Facing
import com.otaliastudios.cameraview.controls.Flash
import com.otaliastudios.cameraview.controls.Mode
import com.otaliastudios.cameraview.controls.PictureFormat
import com.otaliastudios.cameraview.controls.Preview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn

/**
 *  Created by wangyanbin
 *  相机帮助类
 *  https://github.com/natario1/CameraView
 */
@SuppressLint("UnspecifiedRegisterReceiverFlag")
class CameraHelper(private val observer: LifecycleOwner, private val hasReceiver: Boolean = false) : LifecycleEventObserver {
    private var pictureShutterFlag = false // 用于区分部分手机不进入 onPictureShutter 监听
    private var pictureJob: Job? = null // 用于拍摄完成通知系统相册刷新
    private var sourcePath: String? = null // 源文件路径 (每次都会覆盖) -> 拍照模式记录的是上一次的图片路径，录像记录的是上一次预创建的路径
    private var cvFinder: CameraView? = null
    private var listener: OnCameraListener? = null
    private val sound by lazy { MediaActionSound() }
    private val receiver by lazy { KeyEventReceiver() }
    private val context get() = cvFinder?.context

    init {
        observer.lifecycle.addObserver(this)
    }

    /**
     * 绑定页面
     * <com.otaliastudios.cameraview.CameraView
     *     android:id="@+id/camera"
     *     android:layout_width="match_parent"
     *     android:layout_height="match_parent"
     *     app:cameraAutoFocusMarker="@string/cameraview_default_autofocus_marker"
     *     app:cameraAutoFocusResetDelay="1"
     *     app:cameraGestureLongTap="autoFocus"
     *     app:cameraGesturePinch="zoom"
     *     app:cameraGestureTap="autoFocus"
     *     app:cameraMode="picture" />
     *
     * <com.otaliastudios.cameraview.CameraView
     *     android:id="@+id/camera"
     *     android:layout_width="match_parent"
     *     android:layout_height="match_parent"
     *     app:cameraAutoFocusMarker="@string/cameraview_default_autofocus_marker"
     *     app:cameraAutoFocusResetDelay="1"
     *     app:cameraGestureLongTap="autoFocus"
     *     app:cameraGesturePinch="zoom"
     *     app:cameraGestureTap="autoFocus"
     *     app:cameraMode="video"
     *     app:cameraVideoCodec="h264" />
     */
    fun bind(cvFinder: CameraView) {
        this.cvFinder = cvFinder
        cvFinder.apply {
            // 绑定生命周期
            setLifecycleOwner(observer)
            // 是否保持屏幕高亮
            keepScreenOn = true
            // 录像是否录制声音
            playSounds = true
            // 不跟随设备原始方向，由相机内部管理预览方向
            useDeviceOrientation = false
            // 录制开启声音
            audio = Audio.ON
            // 相机底层类型
            engine = Engine.CAMERA2
            // 绘制相机的装载控件
            preview = Preview.GL_SURFACE
            // 打开时镜头默认后置
            facing = Facing.BACK
            // 闪光灯自动
            flash = Flash.AUTO
            // 区分页面传入的相机 view 属于哪种模式
            if (mode == Mode.PICTURE) {
                // 指定拍摄输出的图片格式
                pictureFormat = PictureFormat.JPEG
                addCameraListener(object : CameraListener() {
                    override fun onPictureShutter() {
                        super.onPictureShutter()
                        pictureShutterFlag = true
                        listener?.onShutter()
                    }

                    override fun onPictureTaken(result: PictureResult) {
                        super.onPictureTaken(result)
                        // 部分手机不会进入 onPictureShutter 监听
                        if (!pictureShutterFlag) {
                            listener?.onShutter()
                        }
                        // 在 sd 卡的 Picture 文件夹下创建对应的文件
                        val outputFile = StorageUtil.getOutputFile(IMAGE)
                        if (null != outputFile) {
                            // 内部通过 Handler 产生文件
                            result.toFile(outputFile) { file ->
                                if (null == file || !file.exists()) {
                                    listener?.onTaken(null)
                                } else {
                                    sourcePath = file.absolutePath
                                    listener?.onTaken(sourcePath)
                                    // 高版本通知相册刷新不依赖于广播，而是数据库流刷新
                                    if (hasReceiver) {
                                        pictureJob?.cancel()
                                        pictureJob = flow<Unit> {
                                            requestAffair {
                                                suspendingInsertImageResolver(cvFinder.context, file)
                                            }
                                        }.withHandling().launchIn(observer.lifecycleScope)
                                    }
                                }
                            }
                        } else {
                            listener?.onTaken(null)
                        }
                    }
                })
            } else {
                addCameraListener(object : CameraListener() {
                    // startVideo 正式开启录制
                    override fun onVideoRecordingStart() {
                        super.onVideoRecordingStart()
                        listener?.onRecordingStart(sourcePath)
                    }

                    // stopVideo 方法按下后会触发，此刻可能正在处理录制的文件 onVideoTaken 并不会立刻调取
                    override fun onVideoRecordingEnd() {
                        super.onVideoRecordingEnd()
                        listener?.onRecordingEnd()
                    }

                    // 正式完成录制的回调，获取路径
                    override fun onVideoTaken(result: VideoResult) {
                        super.onVideoTaken(result)
                        listener?.onTaken(result.file.path)
                    }
                })
            }
        }
        if (hasReceiver && cvFinder.mode == Mode.VIDEO) {
            context.doOnReceiver(observer, receiver, IntentFilter().apply {
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
        }
    }

    /**
     * 是否正处于拍摄中的状态
     */
    fun isTaking(): Boolean {
        return if (cvFinder?.mode == Mode.PICTURE) {
            cvFinder?.isTakingPicture.orFalse
        } else {
            cvFinder?.isTakingVideo.orFalse
        }
    }

    /**
     * 镜头复位
     */
    fun reset() {
        cvFinder?.zoom = 0f
    }

    /**
     * 镜头翻转
     */
    fun toggleFacing() {
        if (isTaking()) return
        closeFlash()
        cvFinder?.toggleFacing()
    }

    /**
     * 开关闪光灯
     */
    fun flash() {
        if (isTaking()) return
        if (cvFinder?.facing == Facing.FRONT) {
            R.string.cameraFlashError.toast()
        } else {
            cvFinder?.flash = if (cvFinder?.flash == Flash.TORCH) {
                Flash.OFF
            } else {
                Flash.TORCH
            }
            listener?.onFlash(cvFinder?.flash == Flash.TORCH)
        }
    }

    /**
     * 关灯
     */
    fun closeFlash() {
        if (isTaking()) return
        if (cvFinder?.facing == Facing.BACK) {
            cvFinder?.flash = Flash.OFF
            listener?.onFlash(false)
        }
    }

    /**
     * 拍照
     */
    fun takePicture(snapshot: Boolean = true) {
        if (isTaking()) {
            R.string.cameraPictureShutter.toast()
            return
        }
        sound.play(MediaActionSound.SHUTTER_CLICK)
        pictureShutterFlag = false
        if (snapshot) {
            cvFinder?.takePictureSnapshot()
        } else {
            cvFinder?.takePicture()
        }
    }

    /**
     * 开始录像
     */
    fun takeVideo(snapshot: Boolean = true) {
        if (isTaking()) {
            R.string.cameraVideoShutter.toast()
            return
        }
        val outputFile = StorageUtil.getOutputFile(VIDEO)
        if (null != outputFile) {
            sourcePath = outputFile.absolutePath
            if (snapshot) {
                cvFinder?.takeVideoSnapshot(outputFile)
            } else {
                cvFinder?.takeVideo(outputFile)
            }
        } else {
            listener?.onTaken(null)
        }
    }

    /**
     * 停止录像
     */
    fun stopVideo() {
        cvFinder?.stopVideo()
    }

    /**
     * 设置监听
     */
    fun setOnCameraListener(listener: OnCameraListener) {
        this.listener = listener
    }

    interface OnCameraListener {
        /**
         * 开始存储 [拍照]
         */
        fun onShutter() {}

        /**
         * 开始录制 -> 返回路径可以开一个协程或者计时器实时监控文件大小 [录像]
         */
        fun onRecordingStart(sourcePath: String?) {}

        /**
         * 停止录制 -> 开始存储 [录像]
         */
        fun onRecordingEnd() {}

        /**
         * 拿取到文件 [拍照 / 录像]
         */
        fun onTaken(sourcePath: String?) {}

        /**
         * 闪光灯开关 [拍照 / 录像]
         */
        fun onFlash(isOpen: Boolean) {}
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_PAUSE -> closeFlash()
            Lifecycle.Event.ON_DESTROY -> {
                pictureJob?.cancel()
                sound.release()
                cvFinder?.clearCameraListeners()
                cvFinder = null
                source.lifecycle.removeObserver(this)
            }
            else -> {}
        }
    }

}