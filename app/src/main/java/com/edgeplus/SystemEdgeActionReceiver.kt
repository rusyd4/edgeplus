package com.edgeplus

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.os.Build
import android.util.Log

class SystemEdgeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 34 || intent.action != EDGE_ACTION || sentFromPackage != SYSTEM_UI) return
        val systemUiUid = runCatching { context.packageManager.getApplicationInfo(SYSTEM_UI, 0).uid }.getOrNull()
            ?: return
        if (sentFromUid != systemUiUid || !SystemEdgeSettings.isEnabled(context)) return
        val action = Action.fromId(intent.getStringExtra(ACTION_ID))
        if (action !in delegatedActions) return
        runCatching { ActionExecutor.execute(context, action, intent.getParcelableExtra(RELEASE, Point::class.java)) }
            .onFailure { Log.w(TAG, "System edge action failed: ${action.id}", it) }
    }

    companion object {
        private const val TAG = "EdgePlus"
        private const val APP = "com.edgeplus"
        private const val SYSTEM_UI = "com.android.systemui"
        private const val EDGE_ACTION = "$APP.SYSTEM_EDGE_ACTION"
        private const val ACTION_ID = "action_id"
        private const val RELEASE = "release"
        private val delegatedActions = setOf(
            Action.ROTATE_SCREEN, Action.TOGGLE_AUTO_ROTATE, Action.NOTIFICATIONS,
            Action.QUICK_PANEL, Action.VOLUME_UP, Action.VOLUME_DOWN, Action.VOLUME_PANEL,
            Action.SCREEN_OFF, Action.SCREENSHOT, Action.SCREEN_RECORD
        )

        fun dispatch(context: Context, action: Action, release: Point? = null) {
            if (Build.VERSION.SDK_INT < 34 || context.packageName != SYSTEM_UI || action !in delegatedActions) return
            val intent = Intent(EDGE_ACTION)
                .setComponent(ComponentName(APP, SystemEdgeActionReceiver::class.java.name))
                .putExtra(ACTION_ID, action.id)
            if (release != null) intent.putExtra(RELEASE, release)
            context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
        }
    }
}
