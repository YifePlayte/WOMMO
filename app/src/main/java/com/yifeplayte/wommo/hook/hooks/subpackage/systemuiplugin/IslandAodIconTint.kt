package com.yifeplayte.wommo.hook.hooks.subpackage.systemuiplugin

import android.service.notification.StatusBarNotification
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseSubHook
import com.yifeplayte.wommo.hook.utils.IslandIconTint
import com.yifeplayte.wommo.hook.utils.Log

@Suppress("unused")
object IslandAodIconTint : BaseSubHook() {
    override val key = "island_monochrome_icon_tint"

    override fun hook(subClassLoader: ClassLoader) {
        loadClass("miui.systemui.notification.focus.FocusNotifPreHandler", subClassLoader)
            .findMethod {
                name("onNotificationPosted")
                paramCount(7)
            }.createHook {
                before { param ->
                    val sbn = param.args[0] as? StatusBarNotification ?: return@before
                    val extras = sbn.notification?.extras ?: return@before
                    runCatching { IslandIconTint.whitenPicsIn(extras) }.onFailure {
                        Log.e("Failed to tint AOD island icons", it)
                    }
                }
            }
    }
}
