package com.yifeplayte.wommo.hook.hooks.subpackage.systemuiplugin

import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseSubHook

@Suppress("unused")
object LandscapeDeviceCenterRightPanel : BaseSubHook() {
    override val key = "landscape_device_center_right_panel"
    override fun hook(subClassLoader: ClassLoader) {
        loadClass(
            "miui.systemui.controlcenter.panel.main.devicecenter.entry.DeviceCenterEntryController",
            subClassLoader
        ).findMethod {
            name("getRightOrLeft")
        }.createHook {
            returnConstant(true)
        }
    }
}
