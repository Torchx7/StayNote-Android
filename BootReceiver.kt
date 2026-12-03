package com.example.staynote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Puts the reminder alarms back after the phone restarts or the app is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.scheduleAll(context)
    }
}
