package com.example.staynote

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import java.io.File

/** What the web app can ask the phone to do. Available to the page as `StayNoteNative`. */
class NativeBridge(private val activity: MainActivity) {

    /** Receives the list of upcoming reminders (JSON) and sets phone alarms for them. */
    @JavascriptInterface
    fun setReminders(json: String) {
        ReminderScheduler.save(activity, json)
        ReminderScheduler.scheduleAll(activity)
    }

    @JavascriptInterface
    fun requestNotifications() {
        activity.runOnUiThread { activity.askNotifications() }
    }

    /** Saves a backup file into the Downloads folder. */
    @JavascriptInterface
    fun saveFile(name: String, mime: String, base64: String): Boolean {
        return try {
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safe)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = activity.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                ) ?: return false
                val out = activity.contentResolver.openOutputStream(uri) ?: return false
                out.use { it.write(bytes) }
                true
            } else {
                val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: return false
                File(dir, safe).writeBytes(bytes)
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    /** The app's own version number, used to tell if a newer APK is available. */
    @Suppress("DEPRECATION")
    @JavascriptInterface
    fun versionCode(): Int {
        return try {
            val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
        } catch (e: Exception) {
            0
        }
    }

    /** Opens a GitHub download link in the browser (only github.com links are allowed). */
    @JavascriptInterface
    fun openUrl(url: String) {
        if (!url.startsWith("https://github.com/")) return
        activity.runOnUiThread {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                // no browser available
            }
        }
    }
}
