package com.example.common.widget.dialog

import android.text.Spannable
import android.view.Gravity
import androidx.annotation.ColorRes
import androidx.annotation.DimenRes
import androidx.fragment.app.FragmentActivity
import com.example.common.R
import com.example.common.base.BaseDialog
import com.example.common.databinding.ViewDialogBinding
import com.example.common.utils.function.orNoData
import com.example.common.utils.i18n.i18String
import com.example.framework.utils.function.view.click
import com.example.framework.utils.function.view.gone
import com.example.framework.utils.function.view.applySpannable
import com.example.framework.utils.function.view.textColor
import com.example.framework.utils.function.view.textSize
import com.example.framework.utils.function.view.visible

/**
 * author: wyb
 * date: 2017/8/25.
 * 类似苹果的弹出窗口类
 */
class AppDialog(activity: FragmentActivity) : BaseDialog<ViewDialogBinding>(activity) {
    private var onPositive: (() -> Unit)? = null
    private var onNegative: (() -> Unit)? = null

    override fun onHostActivityDestroy() {
        super.onHostActivityDestroy()
        onPositive = null
        onNegative = null
    }

    /**
     * 确定样式
     */
    fun setPositive(title: String? = i18String(R.string.hint), message: String? = null, positiveText: String? = i18String(R.string.sure), gravity: Int = Gravity.CENTER, hasTitle: Boolean = true): AppDialog {
        return setParams(title, message, positiveText, "", gravity, hasTitle)
    }

    /**
     * 确定/取消 样式
     */
    fun setParams(title: String? = i18String(R.string.hint), message: String? = null, positiveText: String? = i18String(R.string.sure), negativeText: String? = i18String(R.string.cancel), gravity: Int = Gravity.CENTER, hasTitle: Boolean = true): AppDialog {
        mBinding?.apply {
            // 标题
            if (!hasTitle) {
                tvTitle.gone()
            } else {
                tvTitle.visible()
                tvTitle.text = title.orNoData()
            }
            // 内容
            tvMessage.gravity = gravity
            tvMessage.text = message.orNoData()
            // 确定
            tvPositive.apply {
                text = positiveText.orNoData()
                click {
                    dismiss()
                    onPositive?.invoke()
                }
            }
            // 取消
            if (negativeText.isNullOrEmpty()) {
                viewLine.gone()
                tvNegative.gone()
            } else {
                viewLine.visible()
                tvNegative.apply {
                    text = negativeText
                    visible()
                    click {
                        dismiss()
                        onNegative?.invoke()
                    }
                }
            }
        }
        return this
    }

    /**
     * 标题样式
     */
    fun setTitleTheme(@ColorRes colorRes: Int = R.color.appTheme, sizeRes: Int = R.dimen.textSize14): AppDialog {
        mBinding?.tvTitle.textColor(colorRes)
        mBinding?.tvTitle?.textSize(sizeRes)
        return this
    }

    fun setTitleTheme(spannable: Spannable): AppDialog {
        mBinding?.tvTitle.applySpannable(spannable)
        return this
    }

    /**
     * 内容样式
     */
    fun setMessageTheme(@ColorRes colorRes: Int = R.color.textPrimary, @DimenRes sizeRes: Int = R.dimen.textSize14): AppDialog {
        mBinding?.tvMessage.textColor(colorRes)
        mBinding?.tvMessage?.textSize(sizeRes)
        return this
    }

    fun setMessageTheme(spannable: Spannable): AppDialog {
        mBinding?.tvMessage?.applySpannable(spannable)
        return this
    }

    /**
     * 确认样式
     */
    fun setPositiveTheme(@ColorRes colorRes: Int = R.color.appTheme, @DimenRes sizeRes: Int = R.dimen.textSize14): AppDialog {
        mBinding?.tvPositive.textColor(colorRes)
        mBinding?.tvPositive?.textSize(sizeRes)
        return this
    }

    fun setPositiveTheme(spannable: Spannable): AppDialog {
        mBinding?.tvPositive?.applySpannable(spannable)
        return this
    }

    /**
     * 取消样式
     */
    fun setNegativeTheme(@ColorRes colorRes: Int = R.color.appTheme, @DimenRes sizeRes: Int = R.dimen.textSize14): AppDialog {
        mBinding?.tvNegative.textColor(colorRes)
        mBinding?.tvNegative?.textSize(sizeRes)
        return this
    }

    fun setNegativeTheme(spannable: Spannable): AppDialog {
        mBinding?.tvNegative?.applySpannable(spannable)
        return this
    }

    /**
     * 回调监听
     */
    fun setDialogListener(onPositive: () -> Unit = {}, onNegative: () -> Unit = {}): AppDialog {
        this.onPositive = onPositive
        this.onNegative = onNegative
        return this
    }

}