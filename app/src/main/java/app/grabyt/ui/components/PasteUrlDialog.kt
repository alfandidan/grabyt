package app.grabyt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.grabyt.core.YouTubeUrlValidator
import app.grabyt.engine.FormatKind
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.tabular

/**
 * Paste/enter a YouTube link with instant validation and the shared format picker.
 * The clipboard is read only when the user taps Paste (SEC-CLIP-1); nothing that
 * fails validation leaves this dialog or is logged.
 */
@Composable
fun PasteUrlDialog(
    onDismiss: () -> Unit,
    onDownload: (originalUrl: String, canonicalUrl: String, videoId: String, kind: FormatKind, quality: String) -> Unit,
    modifier: Modifier = Modifier,
    initialText: String = "",
    initialKind: FormatKind = FormatKind.VIDEO,
    initialQuality: String = "720p",
    externalError: String? = null,
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf(initialText) }
    var kind by remember { mutableStateOf(initialKind) }
    var quality by remember { mutableStateOf(normalizeQuality(initialKind, initialQuality)) }
    var pasteError by remember { mutableStateOf<String?>(null) }

    val trimmed = text.trim()
    val validation = remember(trimmed) {
        if (trimmed.isEmpty()) null else YouTubeUrlValidator.validate(trimmed)
    }
    val valid = validation as? YouTubeUrlValidator.Result.Valid
    val invalidReason: String? = when {
        validation is YouTubeUrlValidator.Result.Invalid -> {
            when (validation.reason) {
                "empty" -> null
                "too_long" -> "This link is too long to be a YouTube video link."
                else -> "Invalid YouTube link. Paste a youtube.com/watch, youtu.be or Shorts link."
            }
        }
        else -> null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .imePadding()
                .navigationBarsPadding()
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Download from link",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Paste a YouTube video or Shorts link, choose a format, then download.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        pasteError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("YouTube link") },
                    singleLine = true,
                    isError = invalidReason != null || pasteError != null,
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = {
                        TextButton(
                            onClick = {
                                val clip = clipboard.getText()?.text?.trim().orEmpty()
                                if (clip.isEmpty()) {
                                    pasteError = "Clipboard is empty."
                                } else {
                                    text = clip
                                    pasteError = null
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Paste")
                        }
                    },
                    supportingText = {
                        val hint = pasteError ?: invalidReason ?: if (valid != null) "Valid YouTube link" else " "
                        Text(
                            text = hint,
                            color = when {
                                pasteError != null || invalidReason != null -> MaterialTheme.colorScheme.error
                                valid != null -> GrabYtPalette.Success
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        errorBorderColor = MaterialTheme.colorScheme.error,
                    ),
                )

                if (valid != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Link ready",
                                style = MaterialTheme.typography.labelMedium,
                                color = GrabYtPalette.Success,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "youtube.com/watch?v=${valid.videoId}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    FormatPickerControls(
                        kind = kind,
                        quality = quality,
                        onSelect = { newKind, newQuality ->
                            kind = newKind
                            quality = normalizeQuality(newKind, newQuality)
                        },
                        dense = true,
                    )
                }

                if (!externalError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = GrabYtPalette.ErrorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = externalError,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (valid != null) {
                                onDownload(
                                    valid.original,
                                    valid.canonical,
                                    valid.videoId,
                                    kind,
                                    normalizeQuality(kind, quality),
                                )
                            }
                        },
                        enabled = valid != null,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Icon(imageVector = Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Download", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Suppress("unused")
private val unusedColorReference: Color = Color.Transparent
