package com.na.resonate.update

import android.content.Intent
import androidx.core.content.IntentCompat

object IntentCompatHelper {
    fun confirmIntent(source: Intent): Intent? {
        return IntentCompat.getParcelableExtra(source, Intent.EXTRA_INTENT, Intent::class.java)
    }
}
