package io.github.jovalle.watchtower.tv.touch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.github.jovalle.watchtower.tv.R
import io.github.jovalle.watchtower.tv.api.ApiException
import io.github.jovalle.watchtower.tv.api.IssueDetail
import io.github.jovalle.watchtower.tv.api.IssueSummary
import io.github.jovalle.watchtower.tv.api.ServicePage
import io.github.jovalle.watchtower.tv.api.SessionSnapshot
import io.github.jovalle.watchtower.tv.api.UpdateIssueBody
import io.github.jovalle.watchtower.tv.api.WatchtowerApi
import kotlinx.coroutines.launch

private enum class IssueFilter(val value: String, val label: String, val emptyLabel: String) {
    ALL("all", "All", "No issues reported"),
    OPEN("open", "Open", "No open issues"),
    RESOLVED("resolved", "Resolved", "No resolved issues"),
}

private fun issueTypeLabel(type: Int): String = when (type) {
    1 -> "Video Issue"
    2 -> "Audio Issue"
    3 -> "Subtitle Issue"
    else -> "Other Issue"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TouchIssues(api: WatchtowerApi, session: SessionSnapshot, imageLoader: ImageLoader) {
    var filter by rememberSaveable(session) { mutableStateOf(IssueFilter.ALL) }
    var selectedId by rememberSaveable(session) { mutableStateOf<Int?>(null) }
    var page by remember(session, filter) { mutableStateOf<ServicePage<IssueSummary>?>(null) }
    var requestedPage by remember(session, filter) { mutableIntStateOf(1) }
    var refresh by remember { mutableIntStateOf(0) }
    var failure by remember(session, filter) { mutableStateOf<Throwable?>(null) }
    var loading by remember(session, filter) { mutableStateOf(true) }

    LaunchedEffect(session, filter, requestedPage, refresh) {
        loading = true
        failure = null
        try {
            touchResult { api.issues(session, page = requestedPage, filter = filter.value) }
                .onSuccess { next ->
                    page = if (next.page == 1) next else next.copy(
                        items = (page?.items.orEmpty() + next.items).distinctBy { it.id },
                    )
                }
                .onFailure { failure = it }
        } finally {
            loading = false
        }
    }

    fun refreshIssues() {
        requestedPage = 1
        refresh++
    }

    val currentPage = page
    val code = (failure as? ApiException)?.code
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IssueFilter.entries.forEach { option ->
                    FilterChip(
                        selected = option == filter,
                        onClick = { filter = option },
                        label = { Text(option.label) },
                    )
                }
            }
            TextButton(enabled = !loading, onClick = ::refreshIssues) { Text("Refresh") }
        }
        PullToRefreshBox(
            isRefreshing = loading && currentPage != null && requestedPage == 1,
            onRefresh = ::refreshIssues,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    code == "requests_not_linked" -> item {
                        IssueMessage("Seerr Profile Needed", "This Plex profile isn’t linked to Seerr.")
                    }
                    code == "feature_unavailable" -> item {
                        IssueMessage("Issues unavailable", "Seerr isn’t configured on this server.")
                    }
                    failure != null && requestedPage == 1 -> item {
                        IssueMessage("Unable to Load Issues", "Try again to refresh the issue list.") { refresh++ }
                    }
                    currentPage?.items?.isEmpty() == true && !loading -> item {
                        IssueMessage(
                            filter.emptyLabel,
                            if (filter == IssueFilter.ALL) "Reported issues will appear here." else null,
                        )
                    }
                }
                if (code != "requests_not_linked" && code != "feature_unavailable") {
                    items(currentPage?.items.orEmpty(), key = { it.id }) { issue ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { selectedId = issue.id },
                        ) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                headlineContent = { Text(issue.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Column(
                                        modifier = Modifier.padding(top = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            itemVerticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                issueTypeLabel(issue.issueType),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            ActivityStatusPill(issue.status)
                                        }
                                        if (issue.message.isNotBlank()) {
                                            Text(
                                                issue.message,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                                leadingContent = {
                                    TouchArtwork(issue.posterUrl, imageLoader, Modifier.size(44.dp, 66.dp).clip(RoundedCornerShape(8.dp)))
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
                if (loading && (currentPage == null || requestedPage > 1)) item {
                    CircularProgressIndicator(Modifier.padding(horizontal = 4.dp, vertical = 12.dp).size(24.dp), strokeWidth = 2.5.dp)
                } else if (currentPage != null && currentPage.page < currentPage.pages && (failure == null || requestedPage > 1)) {
                    item {
                        if (failure != null && requestedPage > 1) {
                            IssueMessage("Unable to Load More Issues", onRetry = { refresh++ })
                        } else {
                            TextButton(
                                onClick = { requestedPage = currentPage.page + 1 },
                            ) { Text("Load More") }
                        }
                    }
                }
            }
        }
    }

    selectedId?.let { id ->
        TouchIssueDetails(
            api = api,
            session = session,
            id = id,
            summary = currentPage?.items?.firstOrNull { it.id == id },
            onStatusChanged = ::refreshIssues,
            onDismiss = { selectedId = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchIssueDetails(
    api: WatchtowerApi,
    session: SessionSnapshot,
    id: Int,
    summary: IssueSummary?,
    onStatusChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var result by remember(session, id) { mutableStateOf<Result<IssueDetail>?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var comment by rememberSaveable(session, id) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val detail = result?.getOrNull()
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { next -> !saving || next != SheetValue.Hidden },
    )

    LaunchedEffect(session, id, retry) {
        result = null
        result = touchResult { api.issueDetail(session, id) }
    }

    fun update(body: UpdateIssueBody) {
        if (saving) return
        saving = true
        actionError = null
        scope.launch {
            try {
                touchResult { api.updateIssue(session, id, body) }
                    .onSuccess {
                        result = Result.success(it)
                        if (body.action == "comment") comment = "" else onStatusChanged()
                    }
                    .onFailure {
                        actionError = (it as? ApiException)?.message ?: "Unable to update the issue. Try again."
                    }
            } finally {
                saving = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheet,
    ) {
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    detail?.title ?: summary?.title ?: "Issue Details",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDismiss, enabled = !saving) {
                    Icon(painterResource(R.drawable.symbol_close), "Close Issue Details")
                }
            }
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            actionError?.let {
                Text(
                    it,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                )
            }
            when {
                result == null -> CircularProgressIndicator(Modifier.padding(20.dp).size(24.dp))
                detail == null -> IssueMessage("Unable to Load Issue", onRetry = { retry++ })
                else -> Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(issueTypeLabel(detail.issueType), style = MaterialTheme.typography.labelMedium)
                        ActivityStatusPill(detail.status)
                    }
                    if (detail.message.isNotBlank()) Text(detail.message, style = MaterialTheme.typography.bodyLarge)
                    when (detail.status) {
                        "open" -> TextButton(enabled = !saving, onClick = { update(UpdateIssueBody("resolved")) }) {
                            Text("Resolve Issue")
                        }
                        "resolved" -> TextButton(enabled = !saving, onClick = { update(UpdateIssueBody("open")) }) {
                            Text("Reopen Issue")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Comments", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    val comments = if (detail.comments.firstOrNull()?.message == detail.message) {
                        detail.comments.drop(1)
                    } else {
                        detail.comments
                    }
                    if (comments.isEmpty()) {
                        Text("No follow-up comments yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    comments.forEach { reply ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(reply.author ?: "Watchtower Member", style = MaterialTheme.typography.labelMedium)
                            Text(reply.message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    val message = comment.trim()
                    val tooLong = message.length > 2_000
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        enabled = !saving,
                        label = { Text("Add a Comment") },
                        isError = tooLong,
                        supportingText = if (tooLong) ({ Text("Comments can contain up to 2,000 characters.") }) else null,
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !saving && message.isNotEmpty() && !tooLong,
                        onClick = {
                            focus.clearFocus()
                            update(UpdateIssueBody("comment", message))
                        },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Post Comment") }
                }
            }
        }
    }
}

@Composable
private fun IssueMessage(title: String, message: String? = null, onRetry: (() -> Unit)? = null) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (message != null) Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Try Again") }
    }
}
