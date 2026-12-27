package com.samshua.offlineroadtracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager

/** Notification cancel action for pack downloads; partials stay. */
class DownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val uniqueName = intent?.getStringExtra(EXTRA_UNIQUE_NAME) ?: return
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName)
    }

    companion object {
        const val EXTRA_UNIQUE_NAME = "unique_name"
    }
}
