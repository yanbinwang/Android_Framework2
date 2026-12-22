package com.example.mvvm.widget.dialog

import android.view.Gravity.BOTTOM
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.example.common.base.BaseDialog
import com.example.framework.utils.function.view.clear
import com.example.framework.utils.function.view.click
import com.example.framework.utils.function.view.hideIme
import com.example.framework.utils.function.view.showIme
import com.example.framework.utils.function.view.text
import com.example.mvvm.R
import com.example.mvvm.databinding.ViewDialogInputBinding

/**
 * 底部输入框
 */
class InputDialog(activity: FragmentActivity) : BaseDialog<ViewDialogInputBinding>(activity, R.style.InputDialogStyle, MATCH_PARENT, 60, BOTTOM, false) {
    private var listener: ((text: String) -> Unit)? = null

    init {
        setDialogCancelable(true)
        mBinding?.tvSend.click {
            submit()
        }
    }

    fun showIme() {
        mBinding?.etContent.showIme()
    }

    fun hideIme() {
        mBinding?.etContent.hideIme()
    }

    /**
     * 点击确定后的统一处理：
     * 1) 提交输入内容
     * 2) 清理输入内容和输入法
     * 3) 关闭 Dialog
     */
    fun submit() {
        listener?.invoke(content())
        mBinding?.etContent.clear()
        dismiss()
    }

    fun content(): String {
        return mBinding?.etContent.text()
    }

    fun setOnWindowInsetsChanged(insets: WindowInsetsCompat) {
        val isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
        if (!isImeVisible) {
            hideIme()
        }
    }

    fun setOnInputListener(listener: ((text: String) -> Unit)) {
        this.listener = listener
    }

}