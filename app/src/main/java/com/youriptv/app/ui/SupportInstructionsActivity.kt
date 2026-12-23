package com.youriptv.app.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.youriptv.app.R

/** Optional companion setup. Installation and every support session remain user initiated. */
class SupportInstructionsActivity : RemoteActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_support_instructions)
        findViewById<Button>(R.id.support_open).setOnClickListener {
            try {
                startActivity(companionIntent())
            } catch (_: ActivityNotFoundException) {
                showStatus(R.string.support_not_installed)
            } catch (_: SecurityException) {
                showStatus(R.string.support_cannot_open)
            }
        }
        findViewById<Button>(R.id.support_download).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.support_download_url)))
                    .addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: ActivityNotFoundException) {
                showBrowserFallback()
            } catch (_: SecurityException) {
                showBrowserFallback()
            }
        }
        findViewById<ScrollView>(R.id.support_scroll).requestFocus()
    }

    override fun onResume() {
        super.onResume()
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        val installed = packageManager.resolveActivity(companionIntent(), 0) != null
        findViewById<Button>(R.id.support_open).isEnabled = supported && installed
        findViewById<Button>(R.id.support_download).isEnabled = supported
        showStatus(when {
            !supported -> R.string.support_android_required
            installed -> R.string.support_installed
            else -> R.string.support_not_installed
        })
    }

    private fun companionIntent() = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(ComponentName("us.youriptv.support", "us.youriptv.support.MainActivity"))

    private fun showStatus(message: Int) {
        findViewById<TextView>(R.id.support_status).setText(message)
    }

    private fun showBrowserFallback() {
        showStatus(R.string.support_no_browser)
        findViewById<TextView>(R.id.support_url).requestFocus()
    }
}
