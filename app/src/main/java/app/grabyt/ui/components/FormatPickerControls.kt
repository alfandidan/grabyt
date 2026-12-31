package app.grabyt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.grabyt.core.FormatSelector
import app.grabyt.engine.FormatKind
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.tabular
import java.util.Locale

/** Quality values valid for [kind]; switching kind always yields a sensible default. */
fun defaultQualityFor(kind: FormatKind): String =
    if (kind == FormatKind.AUDIO) FormatSelector.AUDIO_M4A else "720p"

fun normalizeQuality(kind: FormatKind, quality: String): String {
    val valid = if (kind == FormatKind.AUDIO) FormatSelector.AUDIO_CONTAINERS else FormatSelector.VIDEO_RESOLUTIONS
    return if (quality in valid) quality else defaultQualityFor(kind)
}

fun qualityLabel(quality: String): String =
    if (quality == FormatSelector.AUDIO_M4A || quality == FormatSelector.AUDIO_MP3) quality.uppercase(Locale.US) else quality

/** Kind + quality from a saved settings pair. */
fun kindFromSettings(defaultFormat: String?): FormatKind =
    if (defaultFormat == "audio") FormatKind.AUDIO else FormatKind.VIDEO

fun qualityFromSettings(defaultFormat: String?, defaultQuality: String?): String =
    normalizeQuality(kindFromSettings(defaultFormat), defaultQuality ?: defaultQualityFor(kindFromSettings(defaultFormat)))

/** "Video MP4 · 720p" / "Audio · M4A" summary used on cards and buttons. */
fun formatSummary(kind: FormatKind, quality: String): String =
    if (kind == FormatKind.AUDIO) "Audio · ${qualityLabel(quality)}" else "Video MP4 · $quality"

/**
 * Format picker shared by the share sheet, paste dialog and Settings: a Video/Audio
 * switch on top and 48dp-tall quality chips below. Values come from [FormatSelector]
 * so UI and backend agree on every label.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormatPickerControls(
    kind: FormatKind,
    quality: String,
    onSelect: (FormatKind, String) -> Unit,
    modifier: Modifier = Modifier,
    approxSizes: Map<String, Long> = emptyMap(),
    enabled: Boolean = true,
    dense: Boolean = false,
) {
    val normalized = normalizeQuality(kind, quality)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KindChip(
                modifier = Modifier.weight(1f),
                selected = kind == FormatKind.VIDEO,
                enabled = enabled,
                icon = Icons.Rounded.Movie,
                label = "Video",
                sublabel = "MP4",
                onClick = {
                    if (kind != FormatKind.VIDEO) onSelect(FormatKind.VIDEO, normalizeQuality(FormatKind.VIDEO, quality))
                },
            )
            KindChip(
                modifier = Modifier.weight(1f),
                selected = kind == FormatKind.AUDIO,
                enabled = enabled,
                icon = Icons.Rounded.MusicNote,
                label = "Audio",
                sublabel = "M4A / MP3",
                onClick = {
                    if (kind != FormatKind.AUDIO) onSelect(FormatKind.AUDIO, normalizeQuality(FormatKind.AUDIO, quality))
                },
            )
        }

        Text(
            text = if (kind == FormatKind.AUDIO) "Audio format" else "Video quality",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val options = if (kind == FormatKind.AUDIO) FormatSelector.AUDIO_CONTAINERS else FormatSelector.VIDEO_RESOLUTIONS
            options.forEach { option ->
                val size = approxSizes["${kind.name}:$option"]
                QualityChip(
                    label = qualityLabel(option),
                    sizeLabel = if (size != null && size > 0L) "≈ " + formatBytes(size) else null,
                    selected = normalized == option,
                    enabled = enabled,
                    onClick = { onSelect(kind, option) },
                )
            }
        }
        if (dense) {
            Text(
                text = if (kind == FormatKind.AUDIO) "Audio is saved to Music/GrabYT." else "Video is saved to Movies/GrabYT.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun KindChip(
    selected: Boolean,
    enabled: Boolean,
    icon: ImageVector,
    label: String,
    sublabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    val content = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier
            .heightIn(min = 56.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "$label, $sublabel" },
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) container else container.copy(alpha = 0.5f),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else GrabYtPalette.InkMuted,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) content else content.copy(alpha = 0.5f),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = sublabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = GrabYtPalette.InkMuted.copy(alpha = if (enabled) 1f else 0.5f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QualityChip(
    label: String,
    sizeLabel: String?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val container: Color
    val content: Color
    val border: Color
    if (selected) {
        container = MaterialTheme.colorScheme.primaryContainer
        content = GrabYtPalette.Ink
        border = MaterialTheme.colorScheme.primary
    } else {
        container = MaterialTheme.colorScheme.surfaceContainerHigh
        content = GrabYtPalette.Ink
        border = MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = if (sizeLabel != null) "$label, approximately ${sizeLabel.removePrefix("≈ ")}" else label
            },
        shape = RoundedCornerShape(12.dp),
        color = if (enabled) container else container.copy(alpha = 0.5f),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (enabled) border else border.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.tabular(),
                color = if (enabled) content else content.copy(alpha = 0.5f),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            if (sizeLabel != null) {
                Spacer(Modifier.width(2.dp))
                Text(
                    text = sizeLabel,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = GrabYtPalette.InkMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
