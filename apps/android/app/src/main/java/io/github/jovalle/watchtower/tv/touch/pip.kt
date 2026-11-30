package io.github.jovalle.watchtower.tv.touch

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect as LayoutRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import io.github.jovalle.watchtower.tv.navigation.PlayerRoute
import kotlin.math.roundToInt

internal fun PlayerRoute.allowsPictureInPicture(castConnected: Boolean): Boolean =
    roomId == null && (offline || !castConnected)

internal fun pictureInPictureRatio(width: Int, height: Int): Pair<Int, Int> = when {
    width <= 0 || height <= 0 -> 16 to 9
    width * 100L > height * 239L -> 239 to 100
    height * 100L > width * 239L -> 100 to 239
    else -> width to height
}

internal class TouchPictureInPicture internal constructor(private val activity: ComponentActivity) {
    var active by mutableStateOf(activity.isInPictureInPictureMode)
        internal set
    internal var bounds by mutableStateOf(LayoutRect.Zero)
    val anchor = Modifier.onGloballyPositioned { bounds = it.boundsInWindow() }

    internal fun params(video: VideoSize, autoEnter: Boolean, fit: Boolean): PictureInPictureParams {
        val width = (video.width * video.pixelWidthHeightRatio).roundToInt()
        val (x, y) = pictureInPictureRatio(width, video.height)
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(x, y))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(autoEnter)
        if (!bounds.isEmpty && fit && width > 0 && video.height > 0) {
            val ratio = width.toFloat() / video.height
            val frameWidth = minOf(bounds.width, bounds.height * ratio)
            val frameHeight = frameWidth / ratio
            val left = bounds.center.x - frameWidth / 2
            val top = bounds.center.y - frameHeight / 2
            val frame = Rect(left.roundToInt(), top.roundToInt(), (left + frameWidth).roundToInt(), (top + frameHeight).roundToInt())
            if (!frame.isEmpty) builder.setSourceRectHint(frame)
        }
        return builder.build()
    }

    internal fun enter(params: PictureInPictureParams): Boolean =
        runCatching { activity.enterPictureInPictureMode(params) }.getOrDefault(false)
}

internal data class TouchPipBinding(
    val active: Boolean,
    val anchor: Modifier,
    val launch: (() -> Boolean)?,
)

@Composable
internal fun touchPictureInPicture(
    activity: ComponentActivity?,
    player: Player,
    eligible: Boolean,
    autoEnter: Boolean,
    fit: Boolean,
): TouchPipBinding {
    if (activity == null || !activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
        return TouchPipBinding(false, Modifier, null)
    }
    val pip = remember(activity) { TouchPictureInPicture(activity) }
    var video by remember(player) { mutableStateOf(player.videoSize) }
    val ready = eligible && video.width > 0 && video.height > 0
    val auto = ready && autoEnter
    val params = pip.params(video, auto, fit)
    val enterOnLeave by rememberUpdatedState(if (auto) ({ pip.enter(params) }) else null)
    DisposableEffect(activity, player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { video = videoSize }
        }
        val modeChanged = Consumer<PictureInPictureModeChangedInfo> { pip.active = it.isInPictureInPictureMode }
        val onLeave = Runnable { enterOnLeave?.invoke() }
        player.addListener(listener)
        activity.addOnPictureInPictureModeChangedListener(modeChanged)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) activity.addOnUserLeaveHintListener(onLeave)
        onDispose {
            player.removeListener(listener)
            activity.removeOnPictureInPictureModeChangedListener(modeChanged)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) activity.removeOnUserLeaveHintListener(onLeave)
            runCatching { activity.setPictureInPictureParams(pip.params(VideoSize.UNKNOWN, false, false)) }
        }
    }
    val source = pip.bounds
    LaunchedEffect(activity, video, auto, fit, source, pip.active) {
        if (!pip.active) runCatching { activity.setPictureInPictureParams(params) }
    }
    return TouchPipBinding(pip.active, pip.anchor, if (ready) ({ pip.enter(params) }) else null)
}
