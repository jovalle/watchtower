package io.github.jovalle.watchtower.tv.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

internal const val TV_APK = "watchtower-tv.apk"
internal const val TV_CHECKSUM = "$TV_APK.sha256"

internal data class TvRelease(val tag: String, val versionCode: Int)

internal fun findTvRelease(body: String, installed: Int): TvRelease? {
    val release = Json.parseToJsonElement(body).jsonObject
    if (release["draft"]?.jsonPrimitive?.booleanOrNull != false ||
        release["prerelease"]?.jsonPrimitive?.booleanOrNull != false
    ) return null

    val tag = release.getValue("tag_name").jsonPrimitive.content
    val version = Regex("""v(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})""")
        .matchEntire(tag) ?: return null
    val (major, minor, patch) = version.destructured
    if (major.toInt() >= 2100) return null

    // Match the version code assigned by the Android release workflow.
    val code = major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
    if (code <= installed) return null
    val assets = release.getValue("assets").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }
    if (TV_APK !in assets || TV_CHECKSUM !in assets) {
        throw IOException("The Android release assets are not available yet")
    }
    return TvRelease(tag, code)
}
