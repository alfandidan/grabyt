package app.grabyt.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.grabyt.data.DownloadItemEntity
import app.grabyt.ui.components.ClipboardBanner
import app.grabyt.ui.components.DownloadProgressRow
import app.grabyt.ui.components.EmptyStateView
import app.grabyt.ui.theme.tabular

/**
 * Downloads tab: clipboard suggestion, active queue, failed items and recently
 * completed files. All actions are delegated up to the ViewModel/Activity.
 */
@Composable
fun DownloadsScreen(
    state: MainUiState,
    onClipboardDownload: () -> Unit,
    onClipboardChooseFormat: () -> Unit,
    onClipboardDismiss: () -> Unit,
    onPasteLink: () -> Unit,
    onPause: (DownloadItemEntity) -> Unit,
    onResume: (DownloadItemEntity) -> Unit,
    onCancel: (DownloadItemEntity) -> Unit,
    onRetry: (DownloadItemEntity) -> Unit,
    onRemove: (DownloadItemEntity) -> Unit,
    onOpen: (DownloadItemEntity) -> Unit,
    onShare: (DownloadItemEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = state.downloads.filter {
        it.status in setOf("QUEUED", "RESOLVING", "DOWNLOADING", "MERGING", "SAVING", "PAUSED")
    }
    val failed = state.downloads.filter { it.status == "FAILED" || it.status == "CANCELLED" }
    val completed = state.downloads.filter { it.status == "COMPLETED" }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.clipboardUrl != null) {
            item(key = "clipboard-banner") {
                ClipboardBanner(
                    onDownload = onClipboardDownload,
                    onChooseFormat = onClipboardChooseFormat,
                    onDismiss = onClipboardDismiss,
                )
            }
        }

        if (state.loading) {
            item(key = "loading") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Loading downloads…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (state.downloads.isEmpty() && state.clipboardUrl == null) {
            item(key = "empty") {
                EmptyStateView(
                    icon = Icons.Rounded.Download,
                    title = "Nothing downloading yet",
                    message = "Share a YouTube link to GrabYT from the YouTube app, or paste a link here to start a download.",
                    actionLabel = "Paste a link",
                    onAction = onPasteLink,
                )
            }
        }

        if (active.isNotEmpty()) {
            item(key = "active-header") {
                SectionHeader(
                    title = "Active",
                    count = active.size,
                    icon = Icons.Rounded.Download,
                    modifier = Modifier.padding(top = if (state.clipboardUrl != null) 4.dp else 8.dp),
                )
            }
            items(active, key = { "active-${it.id}" }) { item ->
                DownloadProgressRow(
                    item = item,
                    onPause = { onPause(item) },
                    onResume = { onResume(item) },
                    onCancel = { onCancel(item) },
                    onRetry = { onRetry(item) },
                    onRemove = { onRemove(item) },
                    onOpen = { onOpen(item) },
                    onShare = { onShare(item) },
                )
            }
        }

        if (failed.isNotEmpty()) {
            item(key = "failed-header") {
                SectionHeader(
                    title = "Needs attention",
                    count = failed.size,
                    icon = Icons.Rounded.History,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(failed, key = { "failed-${it.id}" }) { item ->
                DownloadProgressRow(
                    item = item,
                    onPause = { onPause(item) },
                    onResume = { onResume(item) },
                    onCancel = { onCancel(item) },
                    onRetry = { onRetry(item) },
                    onRemove = { onRemove(item) },
                    onOpen = { onOpen(item) },
                    onShare = { onShare(item) },
                )
            }
        }

        if (completed.isNotEmpty()) {
            item(key = "completed-header") {
                SectionHeader(
                    title = "Completed",
                    count = completed.size,
                    icon = Icons.Rounded.Inbox,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(completed, key = { "completed-${it.id}" }) { item ->
                DownloadProgressRow(
                    item = item,
                    onPause = { onPause(item) },
                    onResume = { onResume(item) },
                    onCancel = { onCancel(item) },
                    onRetry = { onRetry(item) },
                    onRemove = { onRemove(item) },
                    onOpen = { onOpen(item) },
                    onShare = { onShare(item) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 8.dp),
        )
    }
}
