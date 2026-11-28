package com.example.nvdapocket

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates the app from inside the app: finds the newest build on the project's GitHub releases page, downloads the
 * APK itself, checks that it is really this app and signed with the same key, and hands it to Android's installer,
 * so there is no browser and no file manager involved. Android still asks you to confirm the install.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/mahmoud123456cm/NVDA_remote/releases/latest"
    private const val CHECK_EVERY_MS = 6L * 60 * 60 * 1000

    class Release(val build: Int, val title: String, val notes: String, val url: String, val size: Long)

    @Suppress("DEPRECATION")
    fun currentBuild(c: Context): Int = try { c.packageManager.getPackageInfo(c.packageName, 0).versionCode } catch (_: Exception) { 0 }

    /** The button in Settings: always says what it found. */
    fun check(a: Activity) = look(a, true)

    /** When the app opens: at most once every six hours, and silent unless there is something new. */
    fun autoCheck(a: Activity) {
        val p = Store.prefs(a)
        val now = System.currentTimeMillis()
        if (now - p.getLong("lastUpdateCheck", 0L) < CHECK_EVERY_MS) return
        p.edit().putLong("lastUpdateCheck", now).apply()
        look(a, false)
    }

    private fun toast(a: Activity, m: String) = a.runOnUiThread { Toast.makeText(a, m, Toast.LENGTH_LONG).show() }

    private fun look(a: Activity, manual: Boolean) {
        if (manual) Toast.makeText(a, "Checking for updates...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val rel = fetchLatest()
                a.runOnUiThread {
                    if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                    if (rel.build > currentBuild(a)) offer(a, rel)
                    else if (manual) Toast.makeText(a, "You are up to date (build ${currentBuild(a)})", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                ConnLog.add("Update check failed: ${e.message}")
                if (manual) toast(a, "Update check failed: ${e.message}")
            }
        }.start()
    }

    private fun fetchLatest(): Release {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.connectTimeout = 10000; c.readTimeout = 10000
        if (c.responseCode !in 200..299) throw IOException("GitHub answered ${c.responseCode}")
        val j = JSONObject(c.inputStream.bufferedReader().readText())
        val build = j.getString("tag_name").removePrefix("build-").toIntOrNull() ?: 0
        val assets = j.optJSONArray("assets")
        var url: String? = null
        var size = 0L
        if (assets != null) for (i in 0 until assets.length()) {
            val o = assets.getJSONObject(i)
            if (o.optString("name").endsWith(".apk", ignoreCase = true)) { url = o.getString("browser_download_url"); size = o.optLong("size", 0L); break }
        }
        if (url == null) throw IOException("the newest release has no APK file")
        return Release(build, j.optString("name", "Build $build"), j.optString("body", "").trim(), url, size)
    }

    private fun offer(a: Activity, r: Release) {
        val notes = if (r.notes.isEmpty()) "" else "\n\n" + (if (r.notes.length > 600) r.notes.substring(0, 600) + "..." else r.notes)
        AlertDialog.Builder(a).setTitle("Update available")
            .setMessage("Build ${r.build} is ready (you have build ${currentBuild(a)}). ${App.name(a)} downloads it itself" +
                (if (r.size > 0) " (about ${r.size / 1_000_000} MB)" else "") + " and Android then asks you to confirm the install." + notes)
            .setPositiveButton("Update now") { _, _ -> startUpdate(a, r) }
            .setNegativeButton("Later", null).show()
    }

    private fun startUpdate(a: Activity, r: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a).setTitle("Allow installing updates")
                .setMessage("Android needs your permission once. On the next screen turn on \"Allow from this source\" for ${App.name(a)}, " +
                    "then come back and press Check for updates again.")
                .setPositiveButton("Open settings") { _, _ ->
                    try { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) }
                    catch (e: Exception) { toast(a, "Could not open the settings: ${e.message}") }
                }
                .setNegativeButton("Cancel", null).show()
            return
        }
        val tv = TextView(a).apply {
            text = "Starting..."; setPadding(40, 24, 40, 24)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        var cancelled = false
        val dlg = AlertDialog.Builder(a).setTitle("Downloading the update").setView(tv).setCancelable(false)
            .setNegativeButton("Cancel") { _, _ -> cancelled = true }.create()
        dlg.show()
        Thread {
            var err: String? = null
            var file: File? = null
            try {
                file = download(a, r, { line -> a.runOnUiThread { tv.text = line } }) { cancelled }
                a.runOnUiThread { tv.text = "Installing..." }
                install(a, file)
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
                if (!cancelled) CrashLog.log("update", e)
                try { file?.delete() } catch (_: Exception) {}
            }
            a.runOnUiThread {
                try { dlg.dismiss() } catch (_: Exception) {}
                if (err != null) {
                    if (!cancelled) AlertDialog.Builder(a).setTitle("Update failed").setMessage(err).setPositiveButton("Close", null).show()
                } else Toast.makeText(a, "Confirm the install when Android asks", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun download(a: Context, r: Release, progress: (String) -> Unit, cancelled: () -> Boolean): File {
        val dir = File(a.cacheDir, "update")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "update-${r.build}.apk")
        val conn = URL(r.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000; conn.readTimeout = 30000; conn.instanceFollowRedirects = true
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} from GitHub")
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
        conn.inputStream.use { ins ->
            FileOutputStream(f).use { out ->
                val buf = ByteArray(64 * 1024)
                var got = 0L
                var lastUi = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (cancelled()) throw IOException("Cancelled")
                    out.write(buf, 0, n)
                    got += n
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 500) {
                        lastUi = now
                        progress("Downloading: " + (got / 1_000_000) + (if (total > 0) " of " + (total / 1_000_000) else "") + " MB")
                    }
                }
            }
        }
        if (total > 0 && f.length() != total) throw IOException("The download is incomplete (${f.length()} of $total bytes). Try again.")
        verify(a, f)
        return f
    }

    private fun signers(info: PackageInfo?): List<ByteArray> {
        if (info == null) return emptyList()
        if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo ?: return emptyList()
            val arr = if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            return arr?.map { it.toByteArray() } ?: emptyList()
        }
        @Suppress("DEPRECATION")
        return info.signatures?.map { it.toByteArray() } ?: emptyList()
    }

    /** The file must be this app, newer, and signed with the same key, or Android would refuse it with a vague message. */
    @Suppress("DEPRECATION")
    private fun verify(a: Context, f: File) {
        val pm = a.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(f.absolutePath, flags) ?: throw IOException("The downloaded file is not an installable app")
        if (info.packageName != a.packageName) throw IOException("The downloaded file is a different app")
        if (info.versionCode <= currentBuild(a)) throw IOException("The downloaded file is not newer than the installed build")
        val mine = signers(try { pm.getPackageInfo(a.packageName, flags) } catch (_: Exception) { null })
        val theirs = signers(info)
        if (mine.isNotEmpty() && theirs.isNotEmpty() && mine.none { m -> theirs.any { it.contentEquals(m) } })
            throw IOException("The update is signed with a different key than the installed app, so Android would refuse it. " +
                "Export a backup in Settings, uninstall ${App.name(a)} once, install the new build, and import the backup. " +
                "Later updates then work from inside the app.")
    }

    /** Hands the APK to Android's installer. The result comes back to InstallReceiver. */
    private fun install(c: Context, f: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        if (Build.VERSION.SDK_INT >= 31) try { params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) } catch (_: Exception) {}
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            f.inputStream().use { ins ->
                session.openWrite("update.apk", 0, f.length()).use { out ->
                    ins.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(c, InstallReceiver::class.java).setAction(InstallReceiver.ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(c, id, intent, flags).intentSender)
        }
    }
}

/** Receives the installer's answers: asks you to confirm, or reports why the update failed. */
class InstallReceiver : BroadcastReceiver() {
    companion object { const val ACTION = "com.example.nvdapocket.INSTALL_RESULT" }

    override fun onReceive(c: Context, i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                              else i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (AppState.visible) try { c.startActivity(confirm) } catch (e: Exception) { Notify.tap(c, 21, "Tap to install the update", confirm) }
                    else Notify.tap(c, 21, "Tap to install the update", confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> ConnLog.add("Update installed")
            else -> {
                ConnLog.add("Update failed ($status): $msg")
                Toast.makeText(c, "Update failed: " + (if (msg.isNotEmpty()) msg else "status $status"), Toast.LENGTH_LONG).show()
            }
        }
    }
}
