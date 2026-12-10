package com.yifeplayte.wommo.hook.hooks.singlepackage.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseHook
import com.yifeplayte.wommo.hook.utils.ClipboardUtils
import com.yifeplayte.wommo.hook.utils.Log

/**
 * Adapted from YunZiA/HyperStar's AutoCopyVerificationCode.
 *
 * MiuiMms 18.x (HyperOS 4) builds the notification's copy action as a
 * broadcast PendingIntent (`VerificationCodeCopyReceiver`) marked with
 * is_verification_code / function_copy; older builds put the same extra_text
 * on an activity PendingIntent.
 */
@Suppress("unused")
object AutoCopyVerificationCode : BaseHook() {
    override val key = "auto_copy_verification_code"

    private const val EXTRA_TEXT = "extra_text"
    private const val EXTRA_IS_VERIFICATION_CODE = "is_verification_code"
    private const val EXTRA_FUNCTION_TYPE = "function_type"
    private const val FUNCTION_COPY = "function_copy"

    override fun hook() {
        hookPendingIntent("getActivity", requireVerificationCodeMark = false)
        hookPendingIntent("getBroadcast", requireVerificationCodeMark = true)
    }

    private fun hookPendingIntent(factoryName: String, requireVerificationCodeMark: Boolean) {
        hookPendingIntentIfPresent(
            factoryName,
            requireVerificationCodeMark,
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Intent::class.java,
            Int::class.javaPrimitiveType!!
        )
        hookPendingIntentIfPresent(
            factoryName,
            requireVerificationCodeMark,
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Intent::class.java,
            Int::class.javaPrimitiveType!!,
            Bundle::class.java
        )
    }

    private fun hookPendingIntentIfPresent(
        factoryName: String,
        requireVerificationCodeMark: Boolean,
        vararg parameterTypes: Class<*>
    ) {
        val clazzPendingIntent = PendingIntent::class.java
        val methodExists = clazzPendingIntent.methods.any {
            it.name == factoryName && it.parameterTypes.contentEquals(parameterTypes)
        }
        if (!methodExists) return
        runCatching {
            clazzPendingIntent.findMethod {
                name(factoryName)
                params(*parameterTypes)
            }.createHook {
                after { param ->
                    handlePendingIntent(param.args, factoryName, requireVerificationCodeMark)
                }
            }
        }.onFailure {
            Log.w("Failed to hook PendingIntent.$factoryName/${parameterTypes.size}", it)
        }
    }

    private fun handlePendingIntent(
        args: Array<out Any?>,
        factoryName: String,
        requireVerificationCodeMark: Boolean
    ) {
        runCatching {
            val intent = args.getOrNull(2) as? Intent ?: return
            val code = intent.getStringExtra(EXTRA_TEXT)?.trim().orEmpty()
            if (code.isEmpty()) return
            if (requireVerificationCodeMark && !intent.isVerificationCodeCopy()) return
            copyToClipboard(code)
            Log.d("AutoCopyVerificationCode: copied a ${code.length}-char code from PendingIntent.$factoryName")
        }.onFailure {
            Log.w("AutoCopyVerificationCode: failed to copy the code", it)
        }
    }

    private fun Intent.isVerificationCodeCopy(): Boolean =
        getBooleanExtra(EXTRA_IS_VERIFICATION_CODE, false) ||
                getStringExtra(EXTRA_FUNCTION_TYPE) == FUNCTION_COPY

    private fun copyToClipboard(code: String) {
        val extras = PersistableBundle().apply {
            // The MMS app checks this exact key (typo included) to treat the
            // clipboard content as one of its verification codes.
            putBoolean("mms_is_ververification_code", true)
        }
        ClipboardUtils.copy(
            code,
            extras = extras,
        )
    }
}
