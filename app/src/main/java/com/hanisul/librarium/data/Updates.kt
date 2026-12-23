package com.hanisul.librarium.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A newer version waiting in the project's Releases. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String?)

/** The update file is not what it should be, and must not be installed. */
class BadUpdate(why: String) : Exception(why)

/**
 * The only part of the app that uses the internet. It asks GitHub for the latest release, and on the reader's word brings
 * it, checks it and hands it to Android to install. It sends nothing about the reader or the books.
 */
class Updates(private val context: Context) {
    private val folder = File(context.cacheDir, "update")
    private val packages = context.packageManager

    val version: String get() = own().versionName.orEmpty()

    /** The latest release if it is newer than this app, else null. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val source = source ?: return@withContext null
        val connection = open(source)
        try {
            when (val code = connection.answer()) {
                200 -> try { parse(connection.inputStream.use { String(it.readBytes()) }, version) } catch (e: JSONException) { throw IOException(e) }
                // Nothing has been released yet.
                404 -> null
                else -> throw IOException("answer $code")
            }
        } finally { connection.disconnect() }
    }

    /** Brings the file and makes sure it is whole, is this app, and is signed with this app's key. */
    suspend fun download(release: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        clear()
        folder.mkdirs()
        val file = File(folder, "update.apk")
        try {
            val connection = open(release.url)
            val hash = MessageDigest.getInstance("SHA-256")
            var done = 0L
            try {
                val code = connection.answer()
                if (code != 200) throw IOException("answer $code")
                connection.inputStream.use { from ->
                    file.outputStream().use { to ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            ensureActive()
                            val n = from.read(buffer)
                            if (n < 0) break
                            done += n
                            if (done > release.size) throw BadUpdate("longer than announced")
                            to.write(buffer, 0, n)
                            hash.update(buffer, 0, n)
                            onProgress(done.toFloat() / release.size)
                        }
                    }
                }
            } finally { connection.disconnect() }
            if (done != release.size) throw IOException("cut short")
            val sum = hash.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && !release.sha256.equals(sum, true)) throw BadUpdate("checksum")
            check(file)
            file
        } catch (e: Throwable) {
            clear()
            throw e
        }
    }

    private fun check(file: File) {
        val new = packages.getPackageArchiveInfo(file.path, SIGNERS) ?: throw BadUpdate("not an app")
        val old = own()
        if (new.packageName != old.packageName) throw BadUpdate("another app")
        if (PackageInfoCompat.getLongVersionCode(new) <= PackageInfoCompat.getLongVersionCode(old)) throw BadUpdate("not newer")
        val key = signers(old)
        if (key.isEmpty() || signers(new) != key) throw BadUpdate("another key")
    }

    private fun own() = packages.getPackageInfo(context.packageName, SIGNERS)

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> =
        ((if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null) ?: info.signatures).orEmpty().mapNotNull { it?.toCharsString() }.toSet()

    fun mayInstall() = packages.canRequestPackageInstalls()

    /**
     * Gives [file] to Android and deletes it. Android keeps its own copy, checks the signature again, and asks the reader;
     * [onAsked] is called when that question is on screen. Returns false when the installation failed. When it succeeds
     * Android closes the app, so this does not return at all.
     */
    suspend fun install(file: File, onAsked: () -> Unit): Boolean {
        val answer = CompletableDeferred<Boolean>()
        val action = "${context.packageName}.INSTALLED"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                        if (ask == null || runCatching { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) answer.complete(false)
                        else onAsked()
                    }
                    // The reader changed their mind: that is no failure.
                    PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> answer.complete(true)
                    else -> answer.complete(false)
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            withContext(Dispatchers.IO) {
                val installer = packages.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(file.length())
                }
                var id = 0
                try {
                    id = installer.createSession(params)
                    installer.openSession(id).use { session ->
                        session.openWrite("update", 0, file.length()).use { to ->
                            file.inputStream().use { it.copyTo(to) }
                            session.fsync(to)
                        }
                        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        val reply = PendingIntent.getBroadcast(context, id, Intent(action).setPackage(context.packageName), mutable or PendingIntent.FLAG_UPDATE_CURRENT)
                        session.commit(reply.intentSender)
                    }
                } catch (e: Exception) {
                    if (id != 0) runCatching { installer.abandonSession(id) }
                    throw if (e is IOException) e else IOException(e)
                } finally { clear() }
            }
            return answer.await()
        } finally { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun clear() { folder.deleteRecursively() }

    /** At start: whatever an interrupted update left behind. */
    fun tidy() {
        clear()
        packages.packageInstaller.run { mySessions.forEach { runCatching { abandonSession(it.sessionId) } } }
    }

    private fun open(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        // Nothing here says who is asking.
        setRequestProperty("User-Agent", "Librarium")
        setRequestProperty("Accept", if (address == source) "application/vnd.github+json" else "application/octet-stream")
    }

    /** Some phones let the internet be refused to a single app, and then say so in their own way. */
    private fun HttpURLConnection.answer(): Int = try { responseCode } catch (e: SecurityException) { throw IOException(e) }

    companion object {
        /** Tests set this to null, so that they never go online. */
        var source: String? = "https://api.github.com/repos/hani-sul/librarium/releases/latest"

        @Suppress("DEPRECATION")
        private val SIGNERS = PackageManager.GET_SIGNATURES or if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0

        /** The release in GitHub's answer, if it is newer than [installed] and has an app to install. */
        fun parse(json: String, installed: String): Release? {
            val answer = JSONObject(json)
            val version = answer.getString("tag_name").removePrefix("v")
            if (!isNewer(version, installed)) return null
            val files = answer.getJSONArray("assets")
            val app = (0 until files.length()).map(files::getJSONObject).find { it.getString("name").endsWith(".apk") } ?: return null
            val url = app.getString("browser_download_url")
            if (!url.startsWith("https://")) return null
            val sum = app.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            return Release(version, if (answer.isNull("body")) "" else answer.getString("body"), url, app.getLong("size"), sum)
        }

        fun isNewer(version: String, installed: String): Boolean {
            fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
            val a = parts(version)
            val b = parts(installed)
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }

        /** The lines of a release's notes in one language. CHANGELOG.md has a "###" heading for each. */
        fun notesFor(notes: String, arabic: Boolean): List<String> {
            var mine: Boolean? = null
            val chosen = mutableListOf<String>()
            val all = mutableListOf<String>()
            for (raw in notes.lines()) {
                val line = raw.trim()
                if (line.startsWith("#")) { mine = isRtl(line) == arabic; continue }
                val text = line.removePrefix("- ").removePrefix("* ").replace("**", "").replace("`", "")
                if (text.isEmpty() || text.startsWith("<!--")) continue
                all += text
                if (mine == true) chosen += text
            }
            return chosen.ifEmpty { all }.take(20)
        }
    }
}
