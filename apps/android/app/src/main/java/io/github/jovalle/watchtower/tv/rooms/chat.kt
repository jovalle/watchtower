package io.github.jovalle.watchtower.tv.rooms

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal fun roomChatUsesSidePane(widthDp: Int): Boolean = widthDp >= 600

@Composable
internal fun RoomChatDock(
    open: Boolean,
    chat: @Composable (sidePane: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val side = roomChatUsesSidePane(maxWidth.value.toInt())
        val panelWidth = if (side) (maxWidth * .25f).coerceIn(180.dp, 256.dp) else maxWidth
        val panelHeight = if (side) maxHeight else minOf(maxHeight * .47f, 380.dp)
        val reserve by animateDpAsState(
            targetValue = if (!open) 0.dp else if (side) panelWidth else panelHeight,
            animationSpec = tween(180),
            label = "Room Chat Space",
        )
        val endDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(end = if (side) reserve else 0.dp, bottom = if (side) 0.dp else reserve),
            content = content,
        )
        AnimatedVisibility(
            visible = open,
            modifier = Modifier.align(Alignment.BottomEnd).size(panelWidth, panelHeight),
            enter = slideInHorizontally(tween(180)) { it * endDirection },
            exit = slideOutHorizontally(tween(180)) { it * endDirection },
        ) {
            chat(side)
        }
    }
}
