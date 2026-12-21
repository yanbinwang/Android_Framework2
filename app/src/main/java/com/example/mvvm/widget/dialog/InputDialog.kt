package com.example.mvvm.widget.dialog

import android.view.Gravity.BOTTOM
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.example.common.base.BaseDialog
import com.example.framework.utils.function.view.clear
import com.example.framework.utils.function.view.click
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
            hideIme()
        }
    }

    fun showIme() {
//        show()
        mBinding?.etContent.showIme()
    }

    fun hideIme() {
        listener?.invoke(mBinding?.etContent.text())
        mBinding?.etContent.clear()
        dismiss()
    }

    fun setOnWindowInsetsChanged(insets: WindowInsetsCompat) {
        val imeType = WindowInsetsCompat.Type.ime()
        val isImeVisible = insets.isVisible(imeType)
        if (!isImeVisible) {
            hideIme()
        }
    }

    fun setOnInputListener(listener: ((text: String) -> Unit)) {
        this.listener = listener
    }

}