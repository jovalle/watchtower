package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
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
                TouchPoster(media.title, media.posterUrl, imageLoader, {
                    media.ratingKey?.let(onOpen) ?: onExternal(media)
                }, Modifier.width(if (compact) TouchLandscapePosterWidth else 126.dp))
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
) {
    val local = home?.getOrNull()
    val rows = remember(local, discovery) { touchBrowseRows(local, discovery?.getOrNull()?.rows.orEmpty()) }
    val library = local?.rows.orEmpty().filter { it.kind in setOf("recently_added", "recommendations", "collection") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = if (compact) 12.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp),
    ) {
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
                        else -> Text("Enter a movie or series title to search.")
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
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onExternal: (DiscoverItem) -> Unit,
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
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                item("new") {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.CenterEnd) {
                        Button(onClick = { error = null; editName = "" }) { Text("New List") }
                    }
                }
                if (lists.isEmpty()) item("empty") {
                    Text("Create a list to organize and save titles.", Modifier.padding(20.dp))
                }
                items(lists, key = { it.listId }) { list ->
                    ListItem(
                        headlineContent = { Text(list.title) },
                        supportingContent = { Text(list.description?.takeIf(String::isNotBlank) ?: "${list.itemCount} titles") },
                        leadingContent = {
                            TouchArtwork(list.thumbUrls.firstOrNull(), imageLoader, Modifier.size(52.dp, 64.dp).clip(RoundedCornerShape(6.dp)))
                        },
                        modifier = Modifier.clickable(role = Role.Button) { onSelect(list.listId) },
                    )
                }
            }
        }
    } else TouchLoad(session, id, load = { api.listDetail(session, id) }) { loaded ->
        val list = updated ?: loaded
        LazyVerticalGrid(
            columns = GridCells.Adaptive(126.dp),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(list.title, style = MaterialTheme.typography.headlineSmall)
                    list.description?.takeIf(String::isNotBlank)?.let { Text(it) }
                    if (list.canEdit) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { error = null; editName = list.title }) { Text("Rename List") }
                        TextButton(onClick = { error = null; deleteList = true }) { Text("Delete List") }
                    }
                }
            }
            if (list.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("This list is empty.") }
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
                    if (canRemove) TextButton(onClick = { error = null; removeItem = media }) { Text("Remove") }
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
                    OutlinedTextField(name, { name = it }, label = { Text("List Name") }, singleLine = true,
                        enabled = !busy, isError = name.length > 80)
                    if (name.length > 80) Text("Use 80 characters or fewer.", color = MaterialTheme.colorScheme.error)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && name.isNotBlank() && name.length <= 80, onClick = {
                    change {
                        if (id == null) onSelect(api.createList(session, CreateListBody(name.trim())).listId)
                        else updated = api.updateList(session, id, UpdateListBody(title = name.trim()))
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
                            onBack()
                        } else updated = api.removeListItem(session, id, item.itemId)
                        dismiss()
                    }
                }) { Text(if (busy) "Saving…" else action) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { dismiss() }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun TouchDiscoveryDetails(
    media: DiscoverItem,
    api: WatchtowerApi,
    session: SessionSnapshot,
    imageLoader: ImageLoader,
    requestsEnabled: Boolean,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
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
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(media.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TouchArtwork(media.posterUrl, imageLoader, Modifier.size(78.dp, 117.dp).clip(RoundedCornerShape(8.dp)))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(listOfNotNull(media.year?.toString(), if (type == "tv") "Series" else "Movie").joinToString(" · "))
                        Text(when (availability?.status ?: media.status) {
                            "available" -> "Available"
                            "partially_available" -> "Partially Available"
                            "pending" -> "Request Pending"
                            "processing" -> "Request Processing"
                            else -> if (requestsEnabled && loaded == null) "Checking availability…" else "Outside Your Library"
                        }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                media.summary?.let { Text(it) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (loaded?.isFailure == true && !unavailable) {
                    Text("Unable to check availability.")
                    TextButton(onClick = { retry++ }) { Text("Try Again") }
                }
                if (local != null && availability?.canRequest == true) {
                    TextButton(onClick = { onOpen(local) }) { Text("View in Library") }
                }
            }
        },
        confirmButton = {
            if (availability?.canRequest == true) Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            touchResult { api.createRequest(session, CreateRequestBody(type, media.tmdbId)) }
                                .onSuccess { mutation = it }
                                .onFailure { error = it.message ?: "Unable to submit your request." }
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (type == "tv") "Request Series" else "Request Movie") }
            else if (local != null) Button(onClick = { onOpen(local) }) { Text("View in Library") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") } },
    )
}
