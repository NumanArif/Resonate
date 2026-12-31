package com.na.resonate.update

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import java.util.concurrent.Executors

object UpdateGate {
    private const val CHECK_INTERVAL_MS = 5 * 60 * 1000L

    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var pending: ReleaseInfo? = null

    @Volatile
    private var lastCheck = 0L

    @Volatile
    private var checking = false

    fun pendingRelease(): ReleaseInfo? = pending

    fun check(activity: Activity) {
        val known = pending
        if (known != null) {
            if (UpdateChecker.isNewer(known)) {
                show(activity, known)
            } else {
                pending = null
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (checking || (lastCheck != 0L && now - lastCheck < CHECK_INTERVAL_MS)) return
        checking = true
        executor.execute {
            try {
                val latest = UpdateChecker.fetchLatest()
                lastCheck = SystemClock.elapsedRealtime()
                if (latest != null && UpdateChecker.isNewer(latest)) {
                    pending = latest
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) show(activity, latest)
                    }
                }
            } catch (ignored: Exception) {
            } finally {
                checking = false
            }
        }
    }

    private fun show(activity: Activity, info: ReleaseInfo) {
        val intent = Intent(activity, UpdateRequiredActivity::class.java)
            .putExtra(UpdateRequiredActivity.EXTRA_VERSION_CODE, info.versionCode)
            .putExtra(UpdateRequiredActivity.EXTRA_VERSION_NAME, info.versionName)
            .putExtra(UpdateRequiredActivity.EXTRA_APK_URL, info.apkUrl)
            .putExtra(UpdateRequiredActivity.EXTRA_SHA256, info.sha256)
        activity.startActivity(intent)
    }
}
