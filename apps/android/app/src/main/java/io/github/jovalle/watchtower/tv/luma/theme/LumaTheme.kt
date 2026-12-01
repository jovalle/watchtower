package io.github.jovalle.watchtower.tv.luma.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jovalle.watchtower.tv.BuildConfig
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ArtworkColors

object LumaBrand {
    val isOfficialRelease: Boolean get() = BuildConfig.IS_OFFICIAL_RELEASE
    val appName: String get() = if (isOfficialRelease) "Watchtower" else "Watchtower*"
    val shortMark: String get() = if (isOfficialRelease) "W" else "W*"
    val buildChannelLabel: String get() = if (isOfficialRelease) "Official Release" else "Development Build"

    /** Title-cases all-lowercase server names like "watchtower" -> "Watchtower". */
    fun displayServerName(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return "Watchtower"
        if (trimmed.equals("watchtower", ignoreCase = true)) return "Watchtower"
        return if (trimmed == trimmed.lowercase()) {
            trimmed.split(" ").joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        } else {
            trimmed
        }
    }
}

object LumaColors {
    val Black = Color(0xFF000000)
    val DeepCanvas = Color(0xFF070709)
    val PanelBlack = Color(0xFF000000)
    val PopupSurface = Color(0xFF1A1B1E)
    val RailCapsule = Color(0xD80A0A0D)
    val ScrimDark = Color(0xAD000000)
    val White = Color(0xFFFFFFFF)
    val InkOnWhite = Color(0xFF000000)
    val Gold = Color(0xFFE5A00D)
    val GoldBright = Color(0xFFF5B324)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFB6B6C0)
    val TextMuted = Color(0xFF7B7B86)
    val PillTranslucent = Color(0x26FFFFFF)
    val PillDark = Color(0x8A000000)
    val TrackDark = Color(0x70000000)
    val BorderHairline = Color(0x24FFFFFF)
    val BorderActive = Color(0x66FFFFFF)
    val Positive = Color(0xFF34C759)
    val Warning = Color(0xFFF5A623)
    val Danger = Color(0xFFFF453A)
    val Info = Color(0xFF38BDF8)
}

/** Exact measured Plex 2026.23.0 dp spacing on SHIELD (960x540dp logical TV grid). */
object LumaDimens {
    val SafeStart = 64.dp
    val SafeEnd = 48.dp
    val TopBarHeight = 64.dp
    val PosterWidth = 120.dp
    val PosterHeight = 180.dp
    val CardGap = 16.dp
    val EpisodeWidth = 256.dp
    val EpisodeHeight = 144.dp
    val CastWidth = 120.dp
    val CastAvatar = 96.dp
    val ActionCircle = 36.dp
    val ActionGap = 14.dp
    val PanelInset = 16.dp
    val PanelRadius = 16.dp
    val CardRadius = 8.dp
    val RailWidthExpanded = 196.dp
    val RailCapsuleWidth = 38.dp
}

object LumaType {
    private val sans = FontFamily(
        Font(R.font.inter, FontWeight.Normal),
        Font(R.font.inter, FontWeight.Medium),
        Font(R.font.inter, FontWeight.SemiBold),
        Font(R.font.inter, FontWeight.Bold),
    )

    val Display = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        color = LumaColors.TextPrimary,
    )
    val ScreenTitle = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        color = LumaColors.TextPrimary,
    )
    val HeroSubtitle = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        color = LumaColors.TextPrimary,
    )
    val ShelfTitle = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Bold,
        fontSize = 16.5.sp,
        lineHeight = 21.sp,
        color = LumaColors.TextPrimary,
    )
    val NavLabel = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 17.sp,
        color = LumaColors.TextPrimary,
    )
    val Body = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        color = LumaColors.TextPrimary,
    )
    val Meta = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        color = LumaColors.TextSecondary,
    )
    val CardTitle = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
        color = LumaColors.TextPrimary,
    )
    val CardSubtitle = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = LumaColors.TextSecondary,
    )
    val Pill = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 15.sp,
        color = LumaColors.TextPrimary,
    )
    val Micro = TextStyle(
        fontFamily = sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        color = LumaColors.TextPrimary,
    )
}

val LocalAmoledBlack = staticCompositionLocalOf { false }

fun parseHexColor(hex: String?, fallback: Color = LumaColors.DeepCanvas): Color {
    if (hex.isNullOrBlank()) return fallback
    val cleaned = hex.trim().removePrefix("#")
    return runCatching {
        when (cleaned.length) {
            6 -> Color(android.graphics.Color.parseColor("#$cleaned"))
            8 -> Color(android.graphics.Color.parseColor("#$cleaned"))
            else -> fallback
        }
    }.getOrDefault(fallback)
}

/**
 * Plex Luma ambient canvas: pure AMOLED black base blended with a soft artwork-extracted
 * atmospheric wash (unless the user enabled strict AMOLED Black mode in Settings).
 */
@Composable
fun LumaAmbientCanvas(
    colors: ArtworkColors?,
    modifier: Modifier = Modifier,
    defaultTint: Color = Color(0xFF14181D),
    content: @Composable BoxScope.() -> Unit,
) {
    val amoled = LocalAmoledBlack.current
    val targetTopLeft = if (amoled) LumaColors.Black else parseHexColor(colors?.topLeft, defaultTint).copy(alpha = 0.36f)
    val targetTopRight = if (amoled) LumaColors.Black else parseHexColor(colors?.topRight, defaultTint).copy(alpha = 0.24f)
    val targetBottom = if (amoled) LumaColors.Black else parseHexColor(colors?.bottomLeft, LumaColors.Black).copy(alpha = 0.16f)

    val topLeft by animateColorAsState(targetTopLeft, tween(420), label = "lumaTopLeft")
    val topRight by animateColorAsState(targetTopRight, tween(420), label = "lumaTopRight")
    val bottom by animateColorAsState(targetBottom, tween(420), label = "lumaBottom")

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LumaColors.Black)
            .then(
                if (amoled) {
                    Modifier
                } else {
                    Modifier
                        .background(
                            Brush.radialGradient(
                                colors = listOf(topLeft, Color.Transparent),
                                center = Offset(240f, 180f),
                                radius = 1100f,
                            ),
                        )
                        .background(
                            Brush.radialGradient(
                                colors = listOf(topRight, Color.Transparent),
                                center = Offset(1550f, 160f),
                                radius = 1000f,
                            ),
                        )
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, bottom, LumaColors.Black),
                            ),
                        )
                },
            ),
        content = content,
    )
}

@Composable
fun LumaTheme(
    amoledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAmoledBlack provides amoledBlack) {
        content()
    }
}
