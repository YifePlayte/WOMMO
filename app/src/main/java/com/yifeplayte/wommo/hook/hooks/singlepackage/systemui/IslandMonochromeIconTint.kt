package com.yifeplayte.wommo.hook.hooks.singlepackage.systemui

import android.os.Bundle
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseHook
import com.yifeplayte.wommo.hook.utils.IslandIconTint
import com.yifeplayte.wommo.hook.utils.Log

@Suppress("unused")
object IslandMonochromeIconTint : BaseHook() {
    override val key = "island_monochrome_icon_tint"

    override fun hook() {
        loadClass("com.android.systemui.plugins.miui.dynamicisland.DynamicIslandData")
            .findMethod {
                name("setExtras")
                paramCount(1)
            }.createHook {
                after { param ->
                    val extras = param.args[0] as? Bundle ?: return@after
                    runCatching { IslandIconTint.whitenPicsIn(extras) }.onFailure {
                        Log.e("Failed to tint island icons", it)
                    }
                }
            }
    }
}
