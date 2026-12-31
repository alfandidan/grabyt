package app.grabyt.ui.main

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grabyt.core.YouTubeUrlValidator
import app.grabyt.data.DownloadSources
import app.grabyt.ui.components.PasteUrlDialog
import app.grabyt.ui.components.kindFromSettings
import app.grabyt.ui.components.qualityFromSettings
import app.grabyt.ui.theme.GrabYtPalette
import app.grabyt.ui.theme.tabular

/**
 * Root of the three-tab app. Owns dialogs, permission/folder launchers and
 * lifecycle-aware clipboard checks; screens stay presentational.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabYtRoot(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showPasteDialog by remember { mutableStateOf(false) }
    var dialogInitialText by remember { mutableStateOf("") }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Denial is fine: downloads keep running, notifications are just quieter. */ }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.setSafTreeUri(uri.toString())
    }

    LaunchedEffect(Unit) {
        viewModel.loadEngineVersion()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is MainEvent.Toast -> snackbarHostState.showSnackbar(event.message)
                is MainEvent.LaunchIntent -> {
                    val launched = runCatching { context.startActivity(event.intent) }.isSuccess
                    if (!launched) snackbarHostState.showSnackbar("No app is available to open this file.")
                }
            }
        }
    }

    // Clipboard is inspected only while the Activity is resumed (SEC-CLIP-1), and the
    // raw text stays in this local variable; only a validated canonical link is kept.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val clipText = runCatching {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = clipboard.primaryClip ?: return@runCatching null
                    if (clip.itemCount <= 0) null else clip.getItemAt(0).coerceToText(context)?.toString()
                }.getOrNull()
                viewModel.refreshClipboard(clipText)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = showPasteDialog) {
        showPasteDialog = false
        dialogError = null
    }
    BackHandler(enabled = !showPasteDialog && state.tab != MainTab.DOWNLOADS) {
        viewModel.selectTab(MainTab.DOWNLOADS)
    }

    val openPasteDialog: (String) -> Unit = { prefill ->
        dialogInitialText = prefill
        dialogError = null
        showPasteDialog = true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "GrabYT",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = when (state.tab) {
                                MainTab.DOWNLOADS -> "Share a link or paste one to download"
                                MainTab.HISTORY -> "Completed downloads"
                                MainTab.SETTINGS -> "Format, storage and engine"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            val activeCount = state.downloads.count {
                it.status == "QUEUED" || it.status == "RESOLVING" || it.status == "DOWNLOADING" ||
                    it.status == "MERGING" || it.status == "SAVING" || it.status == "PAUSED"
            }
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = state.tab == tab
                    val icon = tabIcon(tab)
                    val label = tabLabel(tab)
                    NavigationBarItem(
                        selected = selected,
                        onClick = { viewModel.selectTab(tab) },
                        icon = {
                            if (tab == MainTab.DOWNLOADS && activeCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                            Text(
                                                text = activeCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        }
                                    },
                                ) {
                                    Icon(imageVector = icon, contentDescription = label)
                                }
                            } else {
                                Icon(imageVector = icon, contentDescription = label)
                            }
                        },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = GrabYtPalette.InkMuted,
                            unselectedTextColor = GrabYtPalette.InkMuted,
                        ),
                    )
                }
            }
        },
        floatingActionButton = {
            if (state.tab != MainTab.SETTINGS) {
                ExtendedFloatingActionButton(
                    onClick = { openPasteDialog("") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(imageVector = Icons.Rounded.AddLink, contentDescription = null)
                    Text(
                        text = "Paste link",
                        modifier = Modifier.padding(start = 8.dp),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
    ) { padding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(padding)
        when (state.tab) {
            MainTab.DOWNLOADS -> DownloadsScreen(
                state = state,
                onClipboardDownload = {
                    val canonical = state.clipboardUrl
                    val parsed = canonical?.let { YouTubeUrlValidator.validate(it) } as? YouTubeUrlValidator.Result.Valid
                    if (parsed != null) {
                        viewModel.enqueueFromDialog(
                            originalUrl = parsed.canonical,
                            canonicalUrl = parsed.canonical,
                            videoId = parsed.videoId,
                            kind = kindFromSettings(state.settings.defaultFormat),
                            quality = qualityFromSettings(state.settings.defaultFormat, state.settings.defaultQuality),
                            source = DownloadSources.CLIPBOARD,
                            onResult = { outcome ->
                                if (outcome.success) viewModel.dismissClipboard()
                            },
                        )
                    }
                },
                onClipboardChooseFormat = {
                    val canonical = state.clipboardUrl
                    if (canonical != null) openPasteDialog(canonical)
                },
                onClipboardDismiss = viewModel::dismissClipboard,
                onPasteLink = { openPasteDialog("") },
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onCancel = viewModel::cancel,
                onRetry = viewModel::retry,
                onRemove = viewModel::remove,
                onOpen = viewModel::openItem,
                onShare = viewModel::shareItem,
                modifier = contentModifier,
            )

            MainTab.HISTORY -> HistoryScreen(
                state = state,
                onQueryChange = viewModel::setHistoryQuery,
                onRedownload = viewModel::redownload,
                onOpen = viewModel::openItem,
                onShare = viewModel::shareItem,
                onDelete = { item, deleteFile -> viewModel.deleteItem(item, deleteFile) },
                onPasteLink = { openPasteDialog("") },
                modifier = contentModifier,
            )

            MainTab.SETTINGS -> SettingsScreen(
                state = state,
                onSaveDefaultFormat = viewModel::setDefaultFormat,
                onAutoDownloadChange = viewModel::setAutoDownloadOnShare,
                onWifiOnlyChange = viewModel::setWifiOnly,
                onChooseFolder = { folderPicker.launch(null) },
                onResetFolder = { viewModel.setSafTreeUri(null) },
                onUpdateEngine = viewModel::updateEngine,
                modifier = contentModifier,
            )
        }
    }

    if (showPasteDialog) {
        PasteUrlDialog(
            initialText = dialogInitialText,
            initialKind = kindFromSettings(state.settings.defaultFormat),
            initialQuality = qualityFromSettings(state.settings.defaultFormat, state.settings.defaultQuality),
            externalError = dialogError,
            onDismiss = {
                showPasteDialog = false
                dialogError = null
            },
            onDownload = { originalUrl, canonicalUrl, videoId, kind, quality ->
                viewModel.enqueueFromDialog(
                    originalUrl = originalUrl,
                    canonicalUrl = canonicalUrl,
                    videoId = videoId,
                    kind = kind,
                    quality = quality,
                    onResult = { outcome ->
                        if (outcome.success) {
                            showPasteDialog = false
                            dialogError = null
                            if (dialogInitialText.isNotBlank() && dialogInitialText == state.clipboardUrl) {
                                viewModel.dismissClipboard()
                            }
                        } else {
                            dialogError = outcome.message ?: "Could not add this download. Try again."
                        }
                    },
                )
            },
        )
    }

}

private fun tabLabel(tab: MainTab): String = when (tab) {
    MainTab.DOWNLOADS -> "Downloads"
    MainTab.HISTORY -> "History"
    MainTab.SETTINGS -> "Settings"
}

private fun tabIcon(tab: MainTab): ImageVector = when (tab) {
    MainTab.DOWNLOADS -> Icons.Rounded.Download
    MainTab.HISTORY -> Icons.Rounded.History
    MainTab.SETTINGS -> Icons.Rounded.Settings
}
