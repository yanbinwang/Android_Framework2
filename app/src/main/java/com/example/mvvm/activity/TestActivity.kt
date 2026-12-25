package com.example.mvvm.activity

import android.os.Bundle
import android.view.View
import android.view.View.OnClickListener
import com.example.common.base.BaseActivity
import com.example.common.config.RouterPath
import com.example.common.utils.builder.toast
import com.example.common.utils.function.deleteFile
import com.example.common.utils.function.isReadableFile
import com.example.framework.utils.function.view.background
import com.example.framework.utils.function.view.clicks
import com.example.framework.utils.function.view.disable
import com.example.framework.utils.function.view.enable
import com.example.mvvm.R
import com.example.mvvm.databinding.ActivityTestBinding
import com.example.thirdparty.media.utils.CameraHelper
import com.therouter.router.Route

/**
 * https://blog.csdn.net/YllP_1230/article/details/130317459
 */
@Route(path = RouterPath.TestActivity)
class TestActivity : BaseActivity<ActivityTestBinding>() ,OnClickListener{
    private val camera by lazy { CameraHelper(this, true) }

    override fun initView(savedInstanceState: Bundle?) {
        super.initView(savedInstanceState)
        mBinding?.titleRoot?.setLeftButton(R.mipmap.ic_btn_back2)?.bind(this)
        mBinding?.camera?.let {
            camera.bind(it)
        }
    }

    override fun initEvent() {
        super.initEvent()
        clicks(mBinding?.ivTake, mBinding?.flFlash, mBinding?.flSwitch)
        camera.setOnCameraListener(object : CameraHelper.OnCameraListener {
            override fun onShutter() {
                mBinding?.mask?.onShutter()
                mBinding?.ivTake.disable()
            }

            override fun onTaken(sourcePath: String?) {
//                if (insertImageResolver(sourcePath)) {
//                    "拍摄完成".toast()
//                } else {
//                    R.string.responseError.toast()
//                    sourcePath.deleteFile()
//                }
//                mBinding?.ivTake.enable()
                if (sourcePath.isReadableFile()) {
                    "拍摄完成".toast()
                } else {
                    R.string.responseError.toast()
                    sourcePath.deleteFile()
                }
                mBinding?.ivTake.enable()
            }

            override fun onFlash(isOpen: Boolean) {
                mBinding?.ivFlash.background(if (isOpen) R.mipmap.ic_flash_on else R.mipmap.ic_flash_off)
            }
        })
    }

    override fun onClick(v: View?) {
        when(v?.id){
            R.id.iv_take -> camera.takePicture()
            R.id.fl_flash -> camera.flash()
            R.id.fl_switch -> camera.toggleFacing()
        }
    }

}