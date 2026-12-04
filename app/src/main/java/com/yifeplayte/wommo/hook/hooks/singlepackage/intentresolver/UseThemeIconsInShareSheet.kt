package com.yifeplayte.wommo.hook.hooks.singlepackage.intentresolver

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

        // The stub returns its own argument on the AOSP path and the themed icon
        // on the HyperOS path, so resolving through the 3-arg overload covers
        // both. Replacing instead of fixing up the result keeps the caller's
        // single createUserBadgedIconBitmap call as the only rasterisation.
        clazzStubImpl.findMethod {
            name("getBadgedIcon")
            paramCount(4)
        }.createHook {
            replace { param ->
                val raw = param.args[0] as? Drawable
                runCatching {
                    methodGetBadgedIcon.invoke(
                        param.thisObject,
                        param.args[1], param.args[2], param.args[3]
                    ) as? Drawable
                }.getOrNull() ?: raw
            }
        }
    }
}
