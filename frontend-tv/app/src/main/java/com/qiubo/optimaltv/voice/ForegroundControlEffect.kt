package com.qiubo.optimaltv.voice

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PermissionInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal fun ForegroundControlEffect(handle: (String, String?) -> Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val owner = LocalLifecycleOwner.current
    val callback = rememberUpdatedState(handle)
    DisposableEffect(activity, owner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!isOrderedBroadcast || owner.lifecycle.currentState != Lifecycle.State.RESUMED ||
                    !activity.hasWindowFocus() || !trustedVoicePermission(context)
                ) return
                val operation = intent.getStringExtra("operation") ?: return
                if (callback.value(operation, intent.getStringExtra("argument"))) {
                    resultCode = Activity.RESULT_OK
                }
            }
        }
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter("com.dongpiandi.voicehelper.action.FOREGROUND_CONTROL_V1"),
            "com.dongpiandi.voicehelper.permission.FOREGROUND_CONTROL",
            null,
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { activity.unregisterReceiver(receiver) }
    }
}

private fun trustedVoicePermission(context: Context): Boolean = runCatching {
    val permission = context.packageManager.getPermissionInfo("com.dongpiandi.voicehelper.permission.FOREGROUND_CONTROL", 0)
    permission.packageName == "com.dongpiandi.voicehelper" &&
        permission.protection == PermissionInfo.PROTECTION_SIGNATURE
}.getOrDefault(false)
