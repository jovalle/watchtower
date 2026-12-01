package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.CreateListBody
import io.github.jovalle.watchtower.tv.api.CreateRequestBody
import io.github.jovalle.watchtower.tv.api.DiscoverItem
import io.github.jovalle.watchtower.tv.api.DiscoverResponse
import io.github.jovalle.watchtower.tv.api.DiscoverRow
import io.github.jovalle.watchtower.tv.api.HomeResponse
import io.github.jovalle.watchtower.tv.api.MediaSummary
import io.github.jovalle.watchtower.tv.api.RequestAvailability
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.UpdateListBody
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import io.github.jovalle.watchtower.tv.api.WatchtowerListDetail
import io.github.jovalle.watchtower.tv.api.WatchtowerListItem
import kotlinx.coroutines.launch

internal fun MediaSummary.toTouchDiscovery(): DiscoverItem? {
    val tmdbId = external?.takeIf { it.provider == "tmdb" }?.id?.toIntOrNull()?.takeIf { it > 0 }
    if (tmdbId == null && ratingKey == null) return null
    return DiscoverItem(tmdbId ?: 0, type, title, year, posterUrl, backdropUrl, summary, ratingKey = ratingKey)
}

private fun DiscoverItem.touchKey(): String =
    if (tmdbId > 0) "$type:$tmdbId" else "plex:$ratingKey"

internal fun touchBrowseRows(home: HomeResponse?, discovery: List<DiscoverRow>): List<DiscoverRow> {
    val trending = home?.rows.orEmpty().filter { it.kind == "trending" }
        .flatMap { it.items.mapNotNull(MediaSummary::toTouchDiscovery) } +
        discovery.filter { it.id == "trending" }.flatMap { it.items }
    val trendingRows = listOf("movie" to "Trending Movies", "show" to "Trending Series").mapNotNull { (type, label) ->
        val items = trending.filter { it.type == type }.distinctBy(DiscoverItem::touchKey)
        items.takeIf { it.isNotEmpty() }?.let { DiscoverRow("trending-$type", label, it) }
    }
    return trendingRows + discovery.filter { it.id != "trending" && it.items.isNotEmpty() }
}

@Composable
internal fun TouchDiscoveryShelf(
    row: DiscoverRow,
    imageLoader: ImageLoader,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    compact: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfHeading(row.title)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row.items.distinctBy(DiscoverItem::touchKey), key = DiscoverItem::touchKey) { media ->
                TouchPoster(
                    media.title,
                    media.posterUrl,
                    imageLoader,
                    { media.ratingKey?.let(onOpen) ?: onExternal(media) },
                    Modifier.width(if (compact) TouchLandscapePosterWidth else 118.dp),
                    note = media.year?.toString(),
                )
            }
        }
    }
}

@Composable
internal fun TouchSearchBrowse(
    home: Result<HomeResponse>?,
    discovery: Result<DiscoverResponse>?,
    imageLoader: ImageLoader,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    compact: Boolean,
    scroll: LazyListState,
    header: (@Composable () -> Unit)? = null,
) {
    val local = home?.getOrNull()
    val rows = remember(local, discovery) { touchBrowseRows(local, discovery?.getOrNull()?.rows.orEmpty()) }
    val library = local?.rows.orEmpty().filter { it.kind in setOf("recently_added", "recommendations", "collection") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = scroll,
        contentPadding = PaddingValues(vertical = if (compact) 12.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp),
    ) {
        if (header != null) item("header") { header() }
        items(rows, key = { "discover:${it.id}" }) { TouchDiscoveryShelf(it, imageLoader, onOpen, onExternal, compact) }
        items(library, key = { "library:${it.id}" }) { TouchShelf(it.title, it.items, imageLoader, onOpen, compact) }
        if (rows.isEmpty() && library.isEmpty()) {
            item("browse-status") {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        home == null || discovery == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        home.isFailure || discovery.isFailure -> {
                            Text("Unable to load suggestions.")
                            TextButton(onClick = onRetry) { Text("Try Again") }
                        }
                        else -> Text("Enter a movie or series title to search.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else if (discovery?.isFailure == true) item("browse-retry") {
            TextButton(onClick = onRetry, modifier = Modifier.padding(horizontal = 20.dp)) { Text("Retry Discovery") }
        }
    }
}

@Composable
internal fun TouchLists(
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    id: String?,
    viewerUserId: String?,
    onSelect: (String, String) -> Unit,
    onTitleChanged: (String) -> Unit = {},
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
    onMessage: (String) -> Unit = {},
) {
    var editName by remember(id) { mutableStateOf<String?>(null) }
    var updated by remember(id) { mutableStateOf<WatchtowerListDetail?>(null) }
    var deleteList by remember(id) { mutableStateOf(false) }
    var removeItem by remember(id) { mutableStateOf<WatchtowerListItem?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                touchResult(action).onFailure { error = it.message ?: "Unable to update this list. Try again." }
            } finally {
                busy = false
            }
        }
    }
    if (id == null) {
        TouchLoad(session, load = { api.lists(session).items }) { lists ->
            if (lists.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.symbol_list),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text("No Lists Yet", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        Text(
                            "Create a list to organize and save movies and series for later.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(onClick = { error = null; editName = "" }) {
                            Icon(painterResource(R.drawable.symbol_plus), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("New List")
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item("new") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            Button(onClick = { error = null; editName = "" }) {
                                Icon(painterResource(R.drawable.symbol_plus), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("New List")
                            }
                        }
                    }
                    items(lists, key = { it.listId }) { list ->
                        val countText = if (list.itemCount == 1) "1 title" else "${list.itemCount} titles"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { onSelect(list.listId, list.title) },
                        ) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                headlineContent = { Text(list.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(
                                        list.description?.takeIf(String::isNotBlank) ?: countText,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingContent = {
                                    TouchArtwork(
                                        list.thumbUrls.firstOrNull(),
                                        imageLoader,
                                        Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                },
                                trailingContent = {
                                    Icon(
                                        painterResource(R.drawable.symbol_chevron),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    } else TouchLoad(session, id, load = { api.listDetail(session, id) }) { loaded ->
        val list = updated ?: loaded
        LaunchedEffect(list.title) { onTitleChanged(list.title) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!list.description.isNullOrBlank() || list.canEdit) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.description?.takeIf(String::isNotBlank)?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (list.canEdit) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { error = null; editName = list.title }) { Text("Rename List") }
                            TextButton(onClick = { error = null; deleteList = true }) {
                                Text("Delete List", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            if (list.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("This List Is Empty", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Add titles to this list from any movie or series page.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(list.items, key = { it.itemId }) { media ->
                val local = media.ratingKey
                val external = media.external?.takeIf { it.provider == "tmdb" }?.id?.toIntOrNull()?.takeIf { it > 0 }
                val open: (() -> Unit)? = when {
                    local != null -> ({ onOpen(local) })
                    external != null -> ({ onExternal(DiscoverItem(external, media.type, media.title, media.year, media.posterUrl)) })
                    else -> null
                }
                Column {
                    TouchPoster(media.title, media.posterUrl, imageLoader, open, note = media.year?.toString())
                    val canRemove = list.canEdit || (list.visibility == "collaborative" && media.addedByUserId == viewerUserId)
                    if (canRemove) TextButton(
                        onClick = { error = null; removeItem = media },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) { Text("Remove") }
                }
            }
        }
    }
    editName?.let { initial ->
        var name by remember(initial) { mutableStateOf(initial) }
        val action = if (id == null) "Create List" else "Rename List"
        AlertDialog(
            onDismissRequest = { if (!busy) editName = null },
            title = { Text(action) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name,
                        { name = it },
                        label = { Text("List Name") },
                        singleLine = true,
                        enabled = !busy,
                        isError = name.length > 80,
                    )
                    if (name.length > 80) Text("Use 80 characters or fewer.", color = MaterialTheme.colorScheme.error)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && name.isNotBlank() && name.length <= 80, onClick = {
                    change {
                        val trimmed = name.trim()
                        if (id == null) {
                            val created = api.createList(session, CreateListBody(trimmed))
                            onSelect(created.listId, created.title)
                            onMessage("Created list “${created.title}”.")
                        } else {
                            val saved = api.updateList(session, id, UpdateListBody(title = trimmed))
                            updated = saved
                            onTitleChanged(saved.title)
                            onMessage("Renamed list to “${saved.title}”.")
                        }
                        editName = null
                    }
                }) { Text(if (busy) "Saving…" else if (id == null) "Create List" else "Save Name") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { editName = null }) { Text("Cancel") } },
        )
    }
    if (id != null && (deleteList || removeItem != null)) {
        val item = removeItem
        val action = if (item == null) "Delete List" else "Remove from List"
        fun dismiss() {
            deleteList = false
            removeItem = null
        }
        AlertDialog(
            onDismissRequest = { if (!busy) dismiss() },
            title = { Text("$action?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (item == null) "This permanently deletes the list." else "Remove ${item.title} from this list?")
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    change {
                        if (item == null) {
                            api.deleteList(session, id)
                            onMessage("List deleted.")
                            onBack()
                        } else {
                            updated = api.removeListItem(session, id, item.itemId)
                            onMessage("Removed “${item.title}” from list.")
                        }
                        dismiss()
                    }
                }) { Text(if (busy) "Saving…" else action) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { dismiss() }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchDiscoveryDetails(
    media: DiscoverItem,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    requestsEnabled: Boolean,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val type = if (media.type == "show") "tv" else "movie"
    val scope = rememberCoroutineScope()
    var retry by remember { mutableStateOf(0) }
    val loaded by produceState<Result<RequestAvailability>?>(null, media, requestsEnabled, retry) {
        value = null
        if (requestsEnabled) value = touchResult { api.requestAvailability(session, type, media.tmdbId) }
    }
    var mutation by remember(media) { mutableStateOf<RequestAvailability?>(null) }
    var busy by remember(media) { mutableStateOf(false) }
    var error by remember(media) { mutableStateOf<String?>(null) }
    val availability = mutation ?: loaded?.getOrNull()
    val unavailable = (loaded?.exceptionOrNull() as? ApiException)?.code in setOf("requests_not_linked", "feature_unavailable")
    val local = availability?.ratingKey ?: media.ratingKey
    val rawStatus = availability?.status ?: media.status
    val statusLabel = when (rawStatus) {
        "available" -> "Available"
        "partially_available" -> "Partially Available"
        "pending" -> "Request Pending"
        "processing" -> "Request Processing"
        else -> if (requestsEnabled && loaded == null) "Checking Availability…" else "Outside Your Library"
    }
    val statusAccent = when (rawStatus) {
        "available" -> MaterialTheme.colorScheme.primary
        "partially_available", "pending", "processing" -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusContainer = when (rawStatus) {
        "available" -> MaterialTheme.colorScheme.primaryContainer
        "partially_available", "pending", "processing" -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = surfaceColor,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                TouchArtwork(media.backdropUrl ?: media.posterUrl, imageLoader, Modifier.fillMaxSize())
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.28f),
                            0.55f to surfaceColor.copy(alpha = 0.3f),
                            1f to surfaceColor,
                        ),
                    ),
                )
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                ) {
                    IconButton(onClick = { if (!busy) onDismiss() }) {
                        Icon(painterResource(R.drawable.symbol_close), "Close", tint = Color.White)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(media.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val meta = listOfNotNull(media.year?.toString(), if (type == "tv") "Series" else "Movie").joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(shape = CircleShape, color = statusContainer) {
                        Text(
                            statusLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = statusAccent,
                        )
                    }
                }
                media.summary?.takeIf(String::isNotBlank)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                if (loaded?.isFailure == true && !unavailable) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Unable to check availability.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { retry++ }) { Text("Try Again") }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (availability?.canRequest == true) {
                        Button(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !busy,
                            onClick = {
                                busy = true
                                error = null
                                scope.launch {
                                    try {
                                        touchResult { api.createRequest(session, CreateRequestBody(type, media.tmdbId)) }
                                            .onSuccess {
                                                mutation = it
                                                onMessage("Requested “${media.title}”.")
                                            }
                                            .onFailure { error = it.message ?: "Unable to submit your request." }
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        ) {
                            Text(if (busy) "Submitting Request…" else if (type == "tv") "Request Series" else "Request Movie")
                        }
                        if (local != null) {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                onClick = { onOpen(local) },
                            ) { Text("View in Library") }
                        }
                    } else if (local != null) {
                        Button(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            onClick = { onOpen(local) },
                        ) { Text("View in Library") }
                    }
                }
            }
        }
    }
}
