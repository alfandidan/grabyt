package app.grabyt.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.grabyt.engine.FormatKind
import app.grabyt.ui.components.FormatPickerControls
import app.grabyt.ui.components.kindFromSettings
import app.grabyt.ui.components.normalizeQuality
import app.grabyt.ui.components.qualityFromSettings
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.tabular

/**
 * Settings tab: default format, share auto-download, Wi-Fi only, save folder
 * (SAF tree) and the self-updating download engine.
 */
@Composable
fun SettingsScreen(
    state: MainUiState,
    onSaveDefaultFormat: (FormatKind, String) -> Unit,
    onAutoDownloadChange: (Boolean) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onChooseFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onUpdateEngine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = state.settings
    val savedKind = kindFromSettings(settings.defaultFormat)
    val savedQuality = qualityFromSettings(settings.defaultFormat, settings.defaultQuality)

    var kind by remember(savedKind) { mutableStateOf(savedKind) }
    var quality by remember(savedKind, savedQuality) { mutableStateOf(savedQuality) }
    val dirty = kind != savedKind || normalizeQuality(kind, quality) != savedQuality

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "default-format") {
            SettingsCard(
                title = "Default format",
                subtitle = "Used for pasted links and auto-download on share.",
                icon = Icons.Rounded.Share,
            ) {
                FormatPickerControls(
                    kind = kind,
                    quality = quality,
                    onSelect = { newKind, newQuality ->
                        kind = newKind
                        quality = normalizeQuality(newKind, newQuality)
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dirty) {
                        TextButton(onClick = {
                            kind = savedKind
                            quality = savedQuality
                        }) {
                            Text("Reset", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(
                        onClick = { onSaveDefaultFormat(kind, quality) },
                        enabled = dirty,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Text("Save default")
                    }
                }
            }
        }

        item(key = "share-behavior") {
            SettingsCard(
                title = "Sharing & network",
                subtitle = "Control what happens when you share a YouTube link to GrabYT.",
                icon = Icons.Rounded.Wifi,
            ) {
                ToggleRow(
                    title = "Auto-download on share",
                    description = "Skip the format sheet and start downloading with the saved default format right away.",
                    checked = settings.autoDownloadOnShare,
                    onCheckedChange = onAutoDownloadChange,
                )
                ToggleRow(
                    title = "Wi-Fi only",
                    description = "Wait for an unmetered Wi-Fi connection before downloading. Mobile data is not used.",
                    checked = settings.wifiOnly,
                    onCheckedChange = onWifiOnlyChange,
                )
            }
        }

        item(key = "storage") {
            SettingsCard(
                title = "Save location",
                subtitle = "Downloads go to Movies/GrabYT (video) or Music/GrabYT (audio) unless you pick a folder.",
                icon = Icons.Rounded.Folder,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (settings.safTreeUri.isNullOrBlank()) "Default folders" else "Custom folder",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = settings.safTreeUri?.let(::prettyTreeLabel) ?: "Movies/GrabYT · Music/GrabYT",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onChooseFolder,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Icon(imageVector = Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose folder")
                    }
                    if (!settings.safTreeUri.isNullOrBlank()) {
                        TextButton(onClick = onResetFolder) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Reset to default", color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }

        item(key = "engine") {
            SettingsCard(
                title = "Download engine",
                subtitle = "The YouTube downloader (yt-dlp) can be updated from its official stable channel.",
                icon = Icons.Rounded.SystemUpdate,
            ) {
                val versionText = state.engineVersion?.takeIf { it.isNotBlank() } ?: settings.engineVersion
                Text(
                    text = if (versionText != null) "Version $versionText" else "Version not checked yet",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onUpdateEngine,
                        enabled = state.engineUpdate != EngineUpdateState.Updating,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (state.engineUpdate == EngineUpdateState.Updating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Checking…")
                        } else {
                            Icon(imageVector = Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Update engine")
                        }
                    }
                    when (val update = state.engineUpdate) {
                        is EngineUpdateState.Message -> {
                            Icon(
                                imageVector = if (update.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (update.success) GrabYtPalette.Success else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = update.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (update.success) GrabYtPalette.Success else MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        else -> Unit
                    }
                }
                Text(
                    text = "Only the official stable update channel is used. Update when a download fails with an engine error.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item(key = "about") {
            SettingsCard(
                title = "About GrabYT",
                subtitle = "Version 1.0.0 · personal sideload build",
                icon = Icons.Rounded.CheckCircle,
            ) {
                Text(
                    text = "No accounts, no ads, no analytics. Links you share are validated before anything is downloaded, and clipboard text is only checked while this app is open.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun prettyTreeLabel(treeUri: String): String {
    val decoded = runCatching { android.net.Uri.parse(treeUri).lastPathSegment }.getOrNull().orEmpty()
    val tail = decoded.substringAfterLast(':').substringAfterLast('/').substringAfterLast(':')
    return tail.ifBlank { treeUri }.take(80)
}
