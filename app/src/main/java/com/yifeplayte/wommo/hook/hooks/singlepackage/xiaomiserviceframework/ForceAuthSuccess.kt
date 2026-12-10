package com.yifeplayte.wommo.hook.hooks.singlepackage.xiaomiserviceframework

import android.os.Bundle
import com.yifeplayte.wommo.hook.hooks.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

@Suppress("unused")
object ForceAuthSuccess : BaseHook() {
    override val key = "force_auth_success_for_xmsf"
    override fun hook() {
        val clazzAuthSession = loadClass("com.xiaomi.xms.auth.AuthSession")
        val clazzAuthError = loadClass("com.xiaomi.xms.auth.AuthError")
        val clazzAuthServiceCallback = loadClass("com.xiaomi.xms.auth.IAuthServiceCallback")
        // Field names are obfuscated per xmsf build; the types are the stable contract.
        val fieldAuthParams = clazzAuthSession.declaredFields
            .single { it.type == Bundle::class.java }
            .apply { isAccessible = true }
        val fieldAuthServiceCallback = clazzAuthSession.declaredFields
            .single { it.type == clazzAuthServiceCallback }
            .apply { isAccessible = true }
        val methodOnAuthResult = clazzAuthServiceCallback.getMethod("onAuthResult", Bundle::class.java)
        val methodOnFailure = clazzAuthSession.findMethod {
            parameterTypes(clazzAuthError)
            returnType(Bundle::class.java)
            notAbstract()
        }
        methodOnFailure.createHook {
            before {
                val authSession = it.thisObject
                val bundleSuccess = Bundle().apply {
                    putInt("result_code", 0)
                    putString("result_msg", "Auth is successful")
                    putBundle("result_auth_params", fieldAuthParams.get(authSession) as? Bundle)
                }
                // The async caller only receives its result through this oneway callback, which the
                // skipped failure method would otherwise invoke with the error bundle.
                runCatching {
                    fieldAuthServiceCallback.get(authSession)?.let { callback ->
                        methodOnAuthResult.invoke(callback, bundleSuccess)
                    }
                }
                it.result = bundleSuccess
            }
        }
    }
}
