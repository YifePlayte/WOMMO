package com.yifeplayte.wommo.hook.hooks.singlepackage.intentresolver

import android.content.pm.ApplicationInfo
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import com.yifeplayte.wommo.hook.hooks.BaseHook
import com.yifeplayte.wommo.utils.Build.HYPER_OS_VERSION

@Suppress("unused")
object UseThemeIconsInShareSheet : BaseHook() {
    override val key = "use_theme_icons_in_share_sheet"
    override val isEnabled = (HYPER_OS_VERSION >= 2) && super.isEnabled

    override fun hook() {
        val clazzStubImpl = loadClass("com.android.intentresolver.TargetPresentationGetterStubImpl")
        val methodGetBadgedIcon = clazzStubImpl.findMethod {
            name("getBadgedIcon")
            paramCount(3)
        }

        clazzStubImpl.findMethod {
            name("getBadgedIcon")
            paramCount(4)
        }.createHook {
            after { param ->
                val drawable = param.args[0] as? Drawable ?: return@after
                // The stub returns its own argument on the AOSP path; the HyperOS
                // path already resolves the icon through the theme engine.
                if (param.result !== drawable) return@after
                val packageManager = param.args[1] as? PackageManager ?: return@after
                val itemInfo = param.args[2] as? PackageItemInfo ?: return@after
                val appInfo = param.args[3] as? ApplicationInfo ?: return@after
                if (itemInfo !== appInfo) return@after
                param.result = methodGetBadgedIcon.invoke(
                    param.thisObject, packageManager, itemInfo, appInfo
                ) as? Drawable ?: return@after
            }
        }
    }
}
