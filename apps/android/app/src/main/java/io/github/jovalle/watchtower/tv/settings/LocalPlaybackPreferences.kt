package io.github.jovalle.watchtower.tv.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import io.github.jovalle.watchtower.tv.R
import java.security.MessageDigest
import io.github.jovalle.watchtower.tv.playback.validatedPlaybackSpeed
import io.github.jovalle.watchtower.tv.api.MediaDetail
import kotlinx.serialization.json.Json

internal data class ChoiceOption(val value: String?, @StringRes val label: Int)

internal val QUALITY_OPTIONS = listOf(
    ChoiceOption("original", R.string.quality_original),
    ChoiceOption("1080p-20", R.string.quality_1080p_20),
    ChoiceOption("1080p-12", R.string.quality_1080p_12),
    ChoiceOption("1080p-8", R.string.quality_1080p_8),
    ChoiceOption("720p-4", R.string.quality_720p_4),
    ChoiceOption("720p-2", R.string.quality_720p_2),
    ChoiceOption("480p-1.5", R.string.quality_480p_15),
)

internal val BITRATE_OPTIONS = listOf(
    ChoiceOption(null, R.string.default_option),
    ChoiceOption("2000", R.string.bitrate_2),
    ChoiceOption("4000", R.string.bitrate_4),
    ChoiceOption("8000", R.string.bitrate_8),
    ChoiceOption("12000", R.string.bitrate_12),
    ChoiceOption("20000", R.string.bitrate_20),
)

internal val LANGUAGE_OPTIONS = listOf(
    ChoiceOption(null, R.string.default_option),
    ChoiceOption("en", R.string.language_english),
    ChoiceOption("es", R.string.language_spanish),
    ChoiceOption("fr", R.string.language_french),
    ChoiceOption("de", R.string.language_german),
    ChoiceOption("it", R.string.language_italian),
    ChoiceOption("pt", R.string.language_portuguese),
    ChoiceOption("ja", R.string.language_japanese),
    ChoiceOption("ko", R.string.language_korean),
    ChoiceOption("zh", R.string.language_chinese),
)

enum class SubtitleMode { AUTO, ALWAYS, FORCED_ONLY, OFF }
enum class VideoDisplayMode { LETTERBOX, STRETCH, ZOOM }
enum class SubtitleBrightness(val alpha: Int) { FULL(255), DIM_75(191), DIM_55(140) }
enum class SubtitleSize(val fraction: Float) { SMALL(0.044f), NORMAL(0.0533f), LARGE(0.066f) }
enum class SubtitleBackground(val alpha: Int) { NONE(0), TRANSLUCENT(145), SOLID(230) }

/** Device-local playback choices for one server profile. Server-side preferences live in /api/v1/preferences. */
data class ProfilePlaybackPrefs(
    val preferredAudioLanguage: String? = null,
    val preferredSubtitleLanguage: String? = null,
    val subtitleMode: SubtitleMode = SubtitleMode.AUTO,
    val preferAudioDescription: Boolean = false,
    val defaultQuality: String = "original",
    val maxBitrateKbps: Int? = null,
    val matchFrameRate: Boolean = true,
    val playbackSpeed: Float = 1f,
    val videoDisplayMode: VideoDisplayMode = VideoDisplayMode.LETTERBOX,
    val subtitleBrightness: SubtitleBrightness = SubtitleBrightness.FULL,
    val subtitleSize: SubtitleSize = SubtitleSize.NORMAL,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.TRANSLUCENT,
    val hideUnwatchedSpoilers: Boolean = false,
    val amoledBlack: Boolean = false,
)

/**
 * Shared by settings (writer) and playback (reader). Keyed by server + effective profile, so switching
 * profiles never applies another profile's choices; cleared for a profile on sign-out.
 */
class LocalPlaybackPreferences(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("playback_prefs", Context.MODE_PRIVATE)
    private val titleJson = Json { ignoreUnknownKeys = true }

    internal fun title(server: String, profile: String, ratingKey: String): TitlePlaybackChoices =
        prefs.getString("${key(server, profile)}.title.$ratingKey", null)?.let {
            runCatching { titleJson.decodeFromString<TitlePlaybackChoices>(it) }.getOrNull()
        } ?: TitlePlaybackChoices()

    internal fun setTitle(server: String, profile: String, ratingKey: String, choices: TitlePlaybackChoices) {
        val storageKey = "${key(server, profile)}.title.$ratingKey"
        val edit = prefs.edit()
        if (choices == TitlePlaybackChoices()) edit.remove(storageKey)
        else edit.putString(storageKey, titleJson.encodeToString(TitlePlaybackChoices.serializer(), choices))
        edit.apply()
    }

    internal fun titleForPlayback(server: String, profile: String, media: MediaDetail): TitlePlaybackChoices =
        listOfNotNull(media.grandparentRatingKey, media.parentRatingKey, media.ratingKey).fold(TitlePlaybackChoices()) { inherited, scope ->
            title(server, profile, scope).inherit(inherited)
        }

    fun get(serverMachineId: String, profileUserId: String): ProfilePlaybackPrefs {
        val k = key(serverMachineId, profileUserId)
        return ProfilePlaybackPrefs(
            preferredAudioLanguage = prefs.getString("$k.audioLanguage", null),
            preferredSubtitleLanguage = prefs.getString("$k.subtitleLanguage", null),
            subtitleMode = prefs.getString("$k.subtitleMode", null)?.let { runCatching { SubtitleMode.valueOf(it) }.getOrNull() } ?: SubtitleMode.AUTO,
            preferAudioDescription = prefs.getBoolean("$k.audioDescription", false),
            defaultQuality = prefs.getString("$k.quality", null) ?: "original",
            maxBitrateKbps = prefs.getInt("$k.maxBitrateKbps", 0).takeIf { it > 0 },
            matchFrameRate = prefs.getBoolean("$k.matchFrameRate", true),
            playbackSpeed = validatedPlaybackSpeed(prefs.getFloat("$k.playbackSpeed", 1f)),
            videoDisplayMode = prefs.getString("$k.videoDisplayMode", null)?.let { runCatching { VideoDisplayMode.valueOf(it) }.getOrNull() } ?: VideoDisplayMode.LETTERBOX,
            subtitleBrightness = prefs.getString("$k.subtitleBrightness", null)?.let { runCatching { SubtitleBrightness.valueOf(it) }.getOrNull() } ?: SubtitleBrightness.FULL,
            subtitleSize = prefs.getString("$k.subtitleSize", null)?.let { runCatching { SubtitleSize.valueOf(it) }.getOrNull() } ?: SubtitleSize.NORMAL,
            subtitleBackground = prefs.getString("$k.subtitleBackground", null)?.let { runCatching { SubtitleBackground.valueOf(it) }.getOrNull() } ?: SubtitleBackground.TRANSLUCENT,
            hideUnwatchedSpoilers = prefs.getBoolean("$k.hideUnwatchedSpoilers", false),
            amoledBlack = prefs.getBoolean("$k.amoledBlack", false),
        )
    }

    fun set(serverMachineId: String, profileUserId: String, value: ProfilePlaybackPrefs) {
        val k = key(serverMachineId, profileUserId)
        prefs.edit()
            .putString("$k.audioLanguage", value.preferredAudioLanguage)
            .putString("$k.subtitleLanguage", value.preferredSubtitleLanguage)
            .putString("$k.subtitleMode", value.subtitleMode.name)
            .putBoolean("$k.audioDescription", value.preferAudioDescription)
            .putString("$k.quality", value.defaultQuality)
            .putInt("$k.maxBitrateKbps", value.maxBitrateKbps ?: 0)
            .putBoolean("$k.matchFrameRate", value.matchFrameRate)
            .putFloat("$k.playbackSpeed", validatedPlaybackSpeed(value.playbackSpeed))
            .putString("$k.videoDisplayMode", value.videoDisplayMode.name)
            .putString("$k.subtitleBrightness", value.subtitleBrightness.name)
            .putString("$k.subtitleSize", value.subtitleSize.name)
            .putString("$k.subtitleBackground", value.subtitleBackground.name)
            .putBoolean("$k.hideUnwatchedSpoilers", value.hideUnwatchedSpoilers)
            .putBoolean("$k.amoledBlack", value.amoledBlack)
            .apply()
    }

    fun clear(serverMachineId: String, profileUserId: String) {
        val k = key(serverMachineId, profileUserId)
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith("$k.") }.forEach(::remove) }.apply()
    }

    private fun key(serverMachineId: String, profileUserId: String): String =
        MessageDigest.getInstance("SHA-256").digest("$serverMachineId:$profileUserId".encodeToByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
}
