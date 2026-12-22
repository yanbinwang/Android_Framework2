package com.example.mvvm.widget

import androidx.lifecycle.LifecycleOwner
import com.example.common.utils.builder.TabLayoutBuilder
import com.example.common.widget.setI18nTabTheme
import com.example.framework.utils.function.inflate
import com.example.framework.utils.function.view.background
import com.example.mvvm.R
import com.example.mvvm.databinding.ItemHomeTabBinding
import com.google.android.material.tabs.TabLayout

/**
 * 首页底部切换
 * tabTitle:
 * @param first -> 选中图片
 * @param second -> 未选图片
 * @param third -> 文字 res
 */
class MainIndicator(observer: LifecycleOwner, tab: TabLayout?) : TabLayoutBuilder<Triple<Int, Int, Int>, ItemHomeTabBinding>(observer, tab) {

    override fun getBindView() = ItemHomeTabBinding.bind(getContext().inflate(R.layout.item_home_tab))

    override fun onBindView(itemBinding: ItemHomeTabBinding?, item: Triple<Int, Int, Int>?, selected: Boolean, index: Int) {
        item ?: return
        val (selectedRes, unSelectedRes, txtRes) = item
        itemBinding?.apply {
            ivIcon.background(if (selected) selectedRes else unSelectedRes)
            tvLabel.setI18nTabTheme(txtRes, selected, R.color.homeTextSelected to R.color.homeTextUnselected, sizeRes = R.dimen.textSize10 to R.dimen.textSize10, padding = 0 to 0)
        }
    }

    fun init() {
        build(listOf(
            Triple(R.mipmap.ic_main_home_on, R.mipmap.ic_main_home, R.string.mainHome),
            Triple(R.mipmap.ic_main_market_on, R.mipmap.ic_main_market, R.string.mainMarket),
            Triple(R.mipmap.ic_main_balance_on, R.mipmap.ic_main_balance, R.string.mainBalance),
            Triple(R.mipmap.ic_main_user_on, R.mipmap.ic_main_user, R.string.mainUser)))
    }

}