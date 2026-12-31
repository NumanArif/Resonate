package com.na.resonate.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import org.schabi.newpipe.BuildConfig

class UpdateRequiredActivity : AppCompatActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var messageView: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var updateButton: Button

    private var versionCode = 0
    private var versionName = ""
    private var apkUrl = ""
    private var sha256 = ""
    private var busy = false
    private var waitingForInstallPermission = false
    private var receiverRegistered = false

    private val installReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = IntentCompatHelper.confirmIntent(intent)
                    if (confirm != null) startActivity(confirm)
                }

                PackageInstaller.STATUS_SUCCESS -> Unit

                else -> {
                    val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                    fail("Install failed. $reason".trim())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(false)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = Unit
            }
        )
        readExtras(intent)
        if (versionCode <= BuildConfig.VERSION_CODE) {
            finish()
            return
        }
        title = "Update required"
        setContentView(buildContent())
        render()
        val filter = IntentFilter(ACTION_INSTALL_RESULT)
        ContextCompat.registerReceiver(this, installReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (versionCode <= BuildConfig.VERSION_CODE) {
            finish()
            return
        }
        if (waitingForInstallPermission && canInstallPackages()) {
            waitingForInstallPermission = false
            startDownload()
        }
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(installReceiver)
        executor.shutdown()
        super.onDestroy()
    }

    private fun readExtras(source: Intent) {
        versionCode = source.getIntExtra(EXTRA_VERSION_CODE, 0)
        versionName = source.getStringExtra(EXTRA_VERSION_NAME).orEmpty()
        apkUrl = source.getStringExtra(EXTRA_APK_URL).orEmpty()
        sha256 = source.getStringExtra(EXTRA_SHA256).orEmpty()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun buildContent(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        messageView = TextView(this).apply { textSize = 16f }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = android.view.View.GONE
        }
        updateButton = Button(this).apply {
            text = "Update now"
            setOnClickListener { onUpdateClicked() }
        }
        root.addView(messageView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(
            progressBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(16) }
        )
        root.addView(
            updateButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply {
                    topMargin = dp(16)
                    gravity = Gravity.END
                }
        )
        return root
    }

    private fun render() {
        messageView.text = "Version $versionName is available. You must update Resonate to keep using it."
        updateButton.isEnabled = !busy
    }

    private fun canInstallPackages(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
    }

    private fun onUpdateClicked() {
        if (busy) return
        if (!canInstallPackages()) {
            waitingForInstallPermission = true
            messageView.text = "Allow Resonate to install updates, then come back to this screen."
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        startDownload()
    }

    private fun setBusy(value: Boolean) {
        busy = value
        updateButton.isEnabled = !value
        progressBar.visibility = if (value) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun fail(message: String) {
        main.post {
            setBusy(false)
            messageView.text = message
            updateButton.text = "Try again"
        }
    }

    private fun startDownload() {
        setBusy(true)
        progressBar.isIndeterminate = false
        progressBar.progress = 0
        messageView.text = "Downloading version $versionName"
        val expectedCode = versionCode
        val url = apkUrl
        val expectedSha = sha256
        executor.execute {
            try {
                val dir = File(getExternalFilesDir(null), "updates")
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create updates folder")
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, "Resonate-$expectedCode.apk")
                download(url, target, expectedSha)
                verifyApk(target, expectedCode)
                main.post { messageView.text = "Installing" }
                install(target)
            } catch (e: Exception) {
                fail("Update failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun download(url: String, target: File, expectedSha: String) {
        UpdateChecker.open(url).use { response ->
            val body = response.body
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        read += count
                        if (total > 0) {
                            val percent = (read * 100 / total).toInt()
                            main.post { progressBar.progress = percent }
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expectedSha.lowercase()) {
                target.delete()
                throw IOException("Checksum mismatch")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun signerHashes(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        } ?: return emptySet()
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(file: File, expectedCode: Int) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException("Downloaded file is not a valid APK")
        if (archive.packageName != packageName) throw IOException("Package name mismatch")
        if (PackageInfoCompat.getLongVersionCode(archive) != expectedCode.toLong()) {
            throw IOException("Version mismatch")
        }
        val installed = packageManager.getPackageInfo(packageName, flags)
        val newSigners = signerHashes(archive)
        if (newSigners.isEmpty() || newSigners != signerHashes(installed)) {
            throw IOException("Signature mismatch")
        }
    }

    private fun install(file: File) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            file.inputStream().use { input ->
                session.openWrite("resonate.apk", 0, file.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val callback = Intent(ACTION_INSTALL_RESULT).setPackage(packageName)
            val pending = PendingIntent.getBroadcast(
                this,
                sessionId,
                callback,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
        }
    }

    companion object {
        const val EXTRA_VERSION_CODE = "com.na.resonate.update.VERSION_CODE"
        const val EXTRA_VERSION_NAME = "com.na.resonate.update.VERSION_NAME"
        const val EXTRA_APK_URL = "com.na.resonate.update.APK_URL"
        const val EXTRA_SHA256 = "com.na.resonate.update.SHA256"
        private const val ACTION_INSTALL_RESULT = "com.na.resonate.update.INSTALL_RESULT"
    }
}
