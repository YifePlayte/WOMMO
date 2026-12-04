package com.yifeplayte.wommo.hook.hooks.singlepackage.intentresolver

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.UserHandle
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.getStaticFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import com.yifeplayte.wommo.hook.hooks.BaseHook
import com.yifeplayte.wommo.utils.Build.HYPER_OS_VERSION

@Suppress("unused")
object HonorDisplayActivityIcon : BaseHook() {
    override val key = "honor_display_activity_icon"
    override val isEnabled = (HYPER_OS_VERSION >= 2) && super.isEnabled

    private const val stringDisplayActivityIcon =
        "com.android.intentresolver.DISPLAY_ACTIVITY_ICON"

    override fun hook() {
        val clazzStub = loadClass("com.android.intentresolver.TargetPresentationGetterStub")
        val stub = clazzStub.getStaticFieldOrNullAs<Any>("sInstance") ?: return
        val methodGetActivityBadgedIcon = clazzStub.findMethod {
            name("getBadgedIcon")
            paramCount(3)
        }
        val clazzSimpleIconFactory = loadClass("com.android.intentresolver.SimpleIconFactory")
        val methodCreateUserBadgedIconBitmap = clazzSimpleIconFactory.getMethod(
            "createUserBadgedIconBitmap", Drawable::class.java, UserHandle::class.java
        )
        val methodCloseIconFactory = clazzSimpleIconFactory.getMethod("close")

        val clazzGetter =
            loadClass("com.android.intentresolver.TargetPresentationGetter\$ActivityInfoPresentationGetter")
        val fieldActivityInfo = clazzGetter.getDeclaredField("mActivityInfo")
            .apply { isAccessible = true }
        val fieldAppInfo = clazzGetter.getDeclaredField("mAppInfo")
            .apply { isAccessible = true }
        val fieldPackageManager = clazzGetter.getDeclaredField("mPm")
            .apply { isAccessible = true }
        // R8 inlined the superclass constructor, so the provider field is
        // reported under either name depending on the build.
        val fieldIconFactoryProvider = runCatching {
            clazzGetter.getDeclaredField("mIconFactoryProvider")
        }.getOrElse {
            clazzGetter.getDeclaredField("mIconFactoryProvider\$1")
        }.apply { isAccessible = true }
        val methodProviderGet = fieldIconFactoryProvider.type.getMethod("get")

        // Skip the original call entirely when the activity icon wins: letting it
        // run would rasterise the app icon first and throw the bitmap away.
        clazzGetter.findMethod {
            name("getIconBitmap")
            paramCount(1)
        }.createHook {
            before { param ->
                val getter = param.thisObject
                val activityInfo = fieldActivityInfo.get(getter) as? ActivityInfo
                    ?: return@before
                if (activityInfo.icon == 0) return@before
                if (activityInfo.metaData?.getBoolean(stringDisplayActivityIcon, false) != true) {
                    return@before
                }
                val packageManager = fieldPackageManager.get(getter) as? PackageManager
                    ?: return@before
                val appInfo = fieldAppInfo.get(getter) as? ApplicationInfo
                    ?: return@before
                // Resolve through the stub so the icon also passes the theme
                // engine, same as the HyperOS chooser path.
                val drawable = runCatching {
                    methodGetActivityBadgedIcon.invoke(
                        stub, packageManager, activityInfo, appInfo
                    ) as? Drawable
                }.getOrNull() ?: return@before
                val provider = fieldIconFactoryProvider.get(getter) ?: return@before
                val iconFactory = runCatching {
                    methodProviderGet.invoke(provider)
                }.getOrNull() ?: return@before
                try {
                    param.result = methodCreateUserBadgedIconBitmap.invoke(
                        iconFactory, drawable, param.args[0]
                    )
                } finally {
                    runCatching { methodCloseIconFactory.invoke(iconFactory) }
                }
            }
        }
    }
}
