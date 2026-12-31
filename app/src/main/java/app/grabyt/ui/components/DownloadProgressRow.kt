package app.grabyt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.grabyt.core.ErrorMapper
import app.grabyt.data.DownloadItemEntity
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.tabular
import kotlin.math.max

/**
 * One card in the Downloads tab. Active items show progress, percentage, a
 * locally estimated speed and ETA; failed items show the mapped plain-language
 * error with Retry; completed items offer Open and Share.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadProgressRow(
    item: DownloadItemEntity,
    modifier: Modifier = Modifier,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onCancel: () -> Unit = {},
    onRetry: () -> Unit = {},
    onRemove: () -> Unit = {},
    onOpen: () -> Unit = {},
    onShare: () -> Unit = {},
) {
    val status = item.status
    val isActive = status == "RESOLVING" || status == "DOWNLOADING" || status == "MERGING" || status == "SAVING"
    val isQueued = status == "QUEUED"
    val isPaused = status == "PAUSED"
    val isFailed = status == "FAILED"
    val isCancelled = status == "CANCELLED"
    val isCompleted = status == "COMPLETED"

    // Speed is not persisted; estimate it from consecutive Room progress samples.
    var lastBytes by remember(item.id) { mutableLongStateOf(item.bytesTransferred) }
    var lastTime by remember(item.id) { mutableLongStateOf(item.updatedAt) }
    var speedBps by remember(item.id) { mutableStateOf<Double?>(null) }

    LaunchedEffect(item.bytesTransferred, item.updatedAt, status) {
        if (status == "DOWNLOADING") {
            val dt = item.updatedAt - lastTime
            val db = item.bytesTransferred - lastBytes
            if (dt in 1..30_000 && db > 0L) {
                val instant = db.toDouble() * 1000.0 / dt.toDouble()
                speedBps = speedBps?.let { it * 0.55 + instant * 0.45 } ?: instant
            }
            if (dt > 0L) {
                lastBytes = item.bytesTransferred
                lastTime = item.updatedAt
            }
        } else {
            speedBps = null
        }
    }

    val percent = progressPercent(item)
    val hasFile = !item.outputUri.isNullOrBlank()
    val title = item.title?.takeIf { it.isNotBlank() } ?: "YouTube video"
    val etaSeconds: Long? = if (status == "DOWNLOADING" && speedBps != null && item.bytesTotal != null) {
        val remaining = max(0L, item.bytesTotal - item.bytesTransferred)
        (remaining / speedBps!!).toLong().takeIf { it in 0..86_400 }
    } else {
        null
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = false) { contentDescription = "$title, ${statusLabel(status)}" },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                FormatBadge(text = formatBadge(item))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isActive && percent != null) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            when {
                isActive || isQueued || isPaused -> {
                    if (isActive) {
                        if (status == "DOWNLOADING" && percent != null) {
                            LinearProgressIndicator(
                                progress = { percent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round,
                            )
                        } else if (status == "MERGING" || status == "SAVING") {
                            LinearProgressIndicator(
                                progress = { 1f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                strokeCap = StrokeCap.Round,
                            )
                        }
                    } else if (isPaused) {
                        LinearProgressIndicator(
                            progress = { (percent ?: 0) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = GrabYtPalette.Warning,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round,
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = MaterialTheme.colorScheme.outline,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = statusLabel(status),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPaused) GrabYtPalette.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (item.bytesTransferred > 0L && item.bytesTotal != null) {
                            MetaDot()
                            Text(
                                text = "${formatBytes(item.bytesTransferred)} / ${formatBytes(item.bytesTotal)}",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (status == "DOWNLOADING" && speedBps != null) {
                            MetaDot()
                            Text(
                                text = formatSpeed(speedBps),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (etaSeconds != null) {
                            MetaDot()
                            Text(
                                text = "ETA ${formatEta(etaSeconds)}",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                isFailed || isCancelled -> {
                    val message = if (isCancelled) "Cancelled." else ErrorMapper.copyFor(item.errorCode)
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (isCancelled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCancelled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                    if (isFailed && ErrorMapper.isRecoverable(item.errorCode) && item.errorCode == ErrorMapper.ENGINE_OUTDATED) {
                        Text(
                            text = "Open Settings to update the download engine, then retry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                isCompleted -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = GrabYtPalette.Success,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Completed",
                            style = MaterialTheme.typography.labelMedium,
                            color = GrabYtPalette.Success,
                        )
                        if (item.sizeBytes != null && item.sizeBytes > 0L) {
                            MetaDot()
                            Text(
                                text = formatBytes(item.sizeBytes),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!item.outputRelativePath.isNullOrBlank()) {
                        Text(
                            text = item.outputRelativePath,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hasFile) {
                        Text(
                            text = "File is missing or was moved. Remove this entry or download it again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = GrabYtPalette.Warning,
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                when {
                    isCompleted -> {
                        Button(
                            onClick = onOpen,
                            enabled = hasFile,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            ActionIcon(Icons.Rounded.OpenInNew)
                            Spacer(Modifier.width(6.dp))
                            Text("Open")
                        }
                        FilledTonalButton(
                            onClick = onShare,
                            enabled = hasFile,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            ActionIcon(Icons.Rounded.Share)
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                        RowAction(label = "Remove", icon = Icons.Rounded.DeleteOutline, onClick = onRemove)
                    }

                    isFailed -> {
                        if (ErrorMapper.isRecoverable(item.errorCode)) {
                            Button(
                                onClick = onRetry,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                ActionIcon(Icons.Rounded.Refresh)
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                        RowAction(label = "Remove", icon = Icons.Rounded.DeleteOutline, onClick = onRemove)
                    }

                    isCancelled -> {
                        RowAction(label = "Remove", icon = Icons.Rounded.DeleteOutline, onClick = onRemove)
                    }

                    isPaused -> {
                        Button(
                            onClick = onResume,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            ActionIcon(Icons.Rounded.PlayArrow)
                            Spacer(Modifier.width(6.dp))
                            Text("Resume")
                        }
                        RowAction(label = "Cancel", icon = Icons.Rounded.Close, onClick = onCancel)
                        RowAction(label = "Remove", icon = Icons.Rounded.DeleteOutline, onClick = onRemove)
                    }

                    else -> {
                        // QUEUED, RESOLVING, DOWNLOADING, MERGING, SAVING
                        if (status == "QUEUED" || status == "RESOLVING" || status == "DOWNLOADING") {
                            RowAction(label = "Pause", icon = Icons.Rounded.Pause, onClick = onPause)
                        }
                        RowAction(label = "Cancel", icon = Icons.Rounded.Close, onClick = onCancel)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MetaDot() {
    Text(
        text = "•",
        modifier = Modifier.padding(horizontal = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = GrabYtPalette.InkMuted.copy(alpha = 0.6f),
    )
}

@Composable
private fun ActionIcon(icon: ImageVector) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
}

@Composable
private fun RowAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
    TextButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Suppress("unused")
private val rowMinHeight = 48
