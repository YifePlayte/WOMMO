package com.yifeplayte.wommo.hook.hooks.subpackage.systemuiplugin

import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseSubHook

@Suppress("unused")
object LandscapeDeviceControlRightPanel : BaseSubHook() {
    override val key = "landscape_device_control_right_panel"
    override fun hook(subClassLoader: ClassLoader) {
        loadClass(
            "miui.systemui.controlcenter.panel.main.devicecontrol.DeviceControlsEntryController",
            subClassLoader
        ).findMethod {
            name("getRightOrLeft")
        }.createHook {
            returnConstant(true)
        }
    }
}
