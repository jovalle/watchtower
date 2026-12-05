package io.github.jovalle.watchtower.tv.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import io.github.jovalle.watchtower.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal object TvUpdater {
    private const val REPO = "jovalle/watchtower"
    private const val MAX_APK_BYTES = 256L * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .callTimeout(5, TimeUnit.MINUTES)
        .build()

    suspend fun check(): TvRelease? = withContext(Dispatchers.IO) {
        fetch("https://api.github.com/repos/$REPO/releases/latest") { body ->
            findTvRelease(body.string(), BuildConfig.VERSION_CODE)
        }
    }

    suspend fun download(context: Context, release: TvRelease): File = withContext(Dispatchers.IO) {
        val origin = "https://github.com/$REPO/releases/download/${release.tag}"
        val expected = fetch("$origin/$TV_CHECKSUM") { body ->
            val checksum = body.byteStream().readNBytesCompat(256).trim()
            Regex("""([a-fA-F0-9]{64})[ \t]+\*?watchtower-tv\.apk""")
                .matchEntire(checksum)?.groupValues?.get(1)
                ?: throw IOException("Invalid release checksum")
        }

        val directory = File(context.cacheDir, "updates")
        directory.mkdirs()
        val staged = File.createTempFile("download", ".apk", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            fetch("$origin/$TV_APK") { body ->
                body.byteStream().use { input ->
                    staged.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_APK_BYTES) throw IOException("Update is too large")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) throw IOException("Update checksum mismatch")

            @Suppress("DEPRECATION")
            val archive = context.packageManager.getPackageArchiveInfo(staged.path, 0)
            if (archive == null || archive.packageName != context.packageName ||
                PackageInfoCompat.getLongVersionCode(archive) != release.versionCode.toLong()
            ) throw IOException("Unexpected update package or version")

            val apk = File(directory, TV_APK)
            if (!staged.renameTo(apk)) throw IOException("Could not stage update")
            apk
        } finally {
            staged.delete()
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private fun <T> fetch(url: String, read: (ResponseBody) -> T): T {
        val request = Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}")
            read(response.body)
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): String {
    val buffer = ByteArray(limit)
    var size = 0
    while (size < limit) {
        val count = read(buffer, size, limit - size)
        if (count < 0) return String(buffer, 0, size, Charsets.UTF_8)
        size += count
    }
    throw IOException("Release checksum is too large")
}
