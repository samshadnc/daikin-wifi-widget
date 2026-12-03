/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * In-app updates from the project's GitHub releases.
 *
 * Checks at most once every 30 days when the app is opened (or on demand), downloads the release APK, verifies its
 * checksum, package name, version and signing certificate, then hands it to Android's installer, which asks the user
 * to confirm. Only GitHub is contacted, and nothing about the user or their air conditioner is sent.
 */
object Updater {
    private const val TAG = "Updater"
    private const val LATEST = "https://api.github.com/repos/samshadnc/daikin-wifi-widget/releases/latest"
    private const val INTERVAL_MS = 30L * 24 * 60 * 60 * 1000
    private const val USER_AGENT = "DaikinControl-Updater"
    private const val RELEASES = "https://github.com/samshadnc/daikin-wifi-widget/releases/latest"

    data class Release(
        val version: String, val notes: String, val page: String, val apkUrl: String, val size: Long, val sha256: String?,
    )

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        /** Downloaded and verified; waiting for "Install unknown apps" permission. */
        data class NeedsPermission(val release: Release, val apk: File) : State
        data class Installing(val release: Release, val apk: File) : State
        data class Failed(val message: String, val release: Release?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE)

    fun autoCheckEnabled(ctx: Context) = prefs(ctx).getBoolean("auto", true)
    fun setAutoCheck(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("auto", on).apply()

    /** Time of the last successful check (epoch ms), or 0 if never. */
    fun lastChecked(ctx: Context) = prefs(ctx).getLong("last_check", 0)

    fun currentVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** Called when the app opens: checks only if enabled and 30 days have passed since the last check. */
    fun checkIfDue(ctx: Context) {
        cleanup(ctx)
        val p = prefs(ctx)
        if (!p.getBoolean("auto", true)) return
        if (System.currentTimeMillis() - p.getLong("last_check", 0) < INTERVAL_MS) return
        check(ctx, manual = false)
    }

    /** Checks now. A monthly (non-manual) check that finds nothing new stays silent. */
    fun check(ctx: Context, manual: Boolean) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        job = scope.launch {
            if (manual) _state.value = State.Checking
            try {
                val r = fetchLatest()
                prefs(app).edit().putLong("last_check", System.currentTimeMillis()).apply()
                _state.value = when {
                    r != null && isNewer(r.version, currentVersion(app)) -> State.Available(r)
                    manual -> State.UpToDate
                    else -> State.Idle
                }
            } catch (e: Exception) {
                Log.w(TAG, "update check failed", e)
                _state.value = if (manual) State.Failed("Couldn't check for updates. Are you online?", null) else State.Idle
            }
        }
    }

    /** Deletes a downloaded update once it is installed (or no longer needed). */
    private fun cleanup(ctx: Context) {
        if (job?.isActive == true || _state.value !is State.Idle) return
        File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() }
    }

    fun dismiss() {
        if (_state.value !is State.Downloading) _state.value = State.Idle
    }

    /** Downloads and verifies the release, then starts the install. */
    fun update(ctx: Context, r: Release) {
        if (job?.isActive == true) return
        val app = ctx.applicationContext
        job = scope.launch {
            _state.value = State.Downloading(r, 0f)
            try {
                val apk = download(app, r) { _state.value = State.Downloading(r, it) }
                verify(app, apk)
                install(app, r, apk)
            } catch (e: Exception) {
                Log.w(TAG, "update failed", e)
                _state.value = State.Failed(e.message ?: "Update failed", r)
            }
        }
    }

    /** Starts the install if allowed, otherwise asks for "Install unknown apps". Safe to call again on resume. */
    fun install(ctx: Context, r: Release, apk: File) {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pm.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission(r, apk)
            return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        _state.value = State.Installing(r, apk)
    }

    /** Opens the system page where the user allows this app to install updates. */
    fun openInstallPermission(ctx: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
    }

    /** "v1.2.3" > "1.2.2"? Compares numeric parts; anything after '-' or '+' is ignored. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    // ---- network

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", USER_AGENT)
    }

    private suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val conn = open(LATEST).apply { setRequestProperty("Accept", "application/vnd.github+json") }
        try {
            if (conn.responseCode == 404) return@withContext null // no releases yet
            if (conn.responseCode != 200) throw java.io.IOException("GitHub returned ${conn.responseCode}")
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (j.optBoolean("draft") || j.optBoolean("prerelease")) return@withContext null
            val assets = j.optJSONArray("assets") ?: return@withContext null
            val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
            val a = apks.firstOrNull { it.optString("name").startsWith("daikin-control") } ?: apks.firstOrNull()
                ?: return@withContext null
            Release(
                version = j.getString("tag_name").removePrefix("v"),
                notes = j.optString("body"),
                page = j.optString("html_url").takeIf { it.startsWith("https://github.com/") } ?: RELEASES,
                apkUrl = a.getString("browser_download_url"),
                size = a.optLong("size"),
                sha256 = a.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            )
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun download(ctx: Context, r: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        if (!r.apkUrl.startsWith("https://")) throw SecurityException("Insecure download link")
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "daikin-control-update.apk")
        val conn = open(r.apkUrl)
        try {
            if (conn.responseCode != 200) throw java.io.IOException("Download failed (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
            val sha = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        sha.update(buf, 0, n)
                        done += n
                        if (total > 0 && done - lastReport > 32 * 1024) {
                            lastReport = done
                            val f = (done.toFloat() / total).coerceIn(0f, 1f)
                            withContext(Dispatchers.Main) { progress(f) }
                        }
                    }
                }
            }
            val hex = sha.digest().joinToString("") { "%02x".format(it) }
            if (r.sha256 != null && hex != r.sha256) {
                out.delete()
                throw SecurityException("Download is corrupted (checksum mismatch). Try again.")
            }
            out
        } finally {
            conn.disconnect()
        }
    }

    // ---- verification (Android's installer enforces the signature too; this gives a clear message first)

    private suspend fun verify(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.path, flags)
            ?: fail(apk, "The downloaded file isn't a valid app.")
        if (archive.packageName != ctx.packageName) fail(apk, "The download is a different app.")
        val installed = pm.getPackageInfo(ctx.packageName, flags)
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
            fail(apk, "The download isn't newer than the installed version.")
        }
        val a = signers(archive)
        val b = signers(installed)
        if (a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()) {
            fail(apk, "The download isn't signed by the developer, so it wasn't installed.")
        }
    }

    private fun fail(apk: File, msg: String): Nothing {
        apk.delete()
        throw SecurityException(msg)
    }

    /** SHA-256 of every signing certificate, including earlier keys in a rotation lineage. */
    private fun signers(info: PackageInfo): Set<String> {
        val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION") info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return certs.map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }
}
