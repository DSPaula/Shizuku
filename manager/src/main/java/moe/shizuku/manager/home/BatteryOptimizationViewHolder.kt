package moe.shizuku.manager.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import moe.shizuku.manager.databinding.HomeBatteryOptimizationBinding
import moe.shizuku.manager.databinding.HomeItemContainerBinding
import moe.shizuku.manager.utils.BatteryOptimizationHelper
import rikka.recyclerview.BaseViewHolder
import rikka.recyclerview.BaseViewHolder.Creator

class BatteryOptimizationViewHolder(binding: HomeBatteryOptimizationBinding, root: View) :
    BaseViewHolder<Any?>(root) {

    companion object {
        val CREATOR = Creator<Any> { inflater: LayoutInflater, parent: ViewGroup? ->
            val outer = HomeItemContainerBinding.inflate(inflater, parent, false)
            val inner = HomeBatteryOptimizationBinding.inflate(inflater, outer.root, true)
            BatteryOptimizationViewHolder(inner, outer.root)
        }
    }

    init {
        binding.button1.setOnClickListener { v: View ->
            BatteryOptimizationHelper.openUnrestrictedSettings(v.context, preferDirectDialogWhenRestricted = true)
        }
    }
}
