package com.yifeplayte.wommo.hook.hooks.singlepackage.intentresolver

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.UserHandle
import io.github.lingqiqi5211.ezhooktool.core.findMethod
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
                val appInfo = fieldAppInfo.get(getter) as? ApplicationInfo
                    ?: return@before
                // No icon of its own means there is nothing to prefer over the app icon.
                if (activityInfo.icon == 0 || activityInfo.icon == appInfo.icon) return@before
                val packageManager = fieldPackageManager.get(getter) as? PackageManager
                    ?: return@before
                // ResolverListController drops GET_META_DATA (mShouldGetActivityMetadata is
                // false), so activityInfo.metaData is always null here and MIUI's own
                // shouldDisplayActivityIcon never matches either. Ask for the component
                // explicitly instead; only entries with their own icon reach this point.
                val declared = runCatching {
                    packageManager.getActivityInfo(
                        ComponentName(activityInfo.packageName, activityInfo.name),
                        PackageManager.GET_META_DATA
                    )
                }.getOrNull() ?: return@before
                if (declared.metaData?.getBoolean(stringDisplayActivityIcon, false) != true) {
                    return@before
                }

                // loadIcon is the same ActivityInfo.loadIcon -> loadItemIcon ->
                // loadUnbadgedItemIcon chain the resolver uses for apps holding
                // SUBSTITUTE_SHARE_TARGET_APP_NAME_AND_ICON, so the theme engine
                // answers with the activity's own themed icon.
                val drawable = runCatching { declared.loadIcon(packageManager) }.getOrNull()
                    ?: return@before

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
