package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import com.example.R
import com.example.data.db.ExportJobEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.ProjectEntity
import com.example.data.model.TemplatePreset
import com.example.domain.TimelineEngine
import com.example.ui.DanteViewModel
import com.example.ui.EditorTool
import com.example.ui.HomeTab
import com.example.ui.components.DanteBadge
import com.example.ui.components.DanteEmptyHint
import com.example.ui.theme.DanteBg
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteDanger
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteText

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun HomeScreen(viewModel: DanteViewModel) {
    val activeTab by viewModel.homeTab.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val media by viewModel.allMedia.collectAsStateWithLifecycle()
    val exports by viewModel.recentExports.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val editorState by viewModel.editor.collectAsStateWithLifecycle()
    val rpcState by viewModel.rpcState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(editorState.toastMessage) {
        val msg = editorState.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    var pendingTemplate by remember { mutableStateOf<TemplatePreset?>(null) }
    var pendingTool by remember { mutableStateOf<EditorTool?>(null) }
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    // Zero-permission Android Photo Picker — project is created ONLY after selection!
    val createProjectPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.createProjectFromPickedMedia(uris, template = pendingTemplate, pendingTool = pendingTool)
        }
        pendingTemplate = null
        pendingTool = null
    }

    // Zero-permission Storage Access Framework (SAF) picker for File Manager, Downloads, SD Card & Audio (MP3/WAV/M4A)
    val createProjectDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.createProjectFromPickedMedia(uris, template = pendingTemplate, pendingTool = pendingTool)
        }
        pendingTemplate = null
        pendingTool = null
    }

    val libraryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 16),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importLibraryMedia(uris)
    }

    val libraryDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importLibraryMedia(uris)
    }

    fun launchGalleryForProject() {
        runCatching {
            createProjectPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }.onFailure {
            runCatching {
                createProjectDocPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
            }.onFailure {
                viewModel.showToast("Tidak dapat membuka pemilih file di perangkat ini.")
            }
        }
    }

    fun launchFilesForProject() {
        runCatching {
            createProjectDocPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
        }.onFailure {
            viewModel.showToast("Tidak dapat membuka pengelola file di perangkat ini.")
        }
    }

    fun launchGalleryForLibrary() {
        runCatching {
            libraryPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }.onFailure {
            runCatching {
                libraryDocPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
            }.onFailure {
                viewModel.showToast("Tidak dapat membuka pemilih media di perangkat ini.")
            }
        }
    }

    fun launchFilesForLibrary() {
        runCatching {
            libraryDocPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
        }.onFailure {
            viewModel.showToast("Tidak dapat membuka pengelola file di perangkat ini.")
        }
    }

    BackHandler(enabled = activeTab != HomeTab.EDIT) {
        viewModel.selectHomeTab(HomeTab.EDIT)
    }

    val navItems = remember {
        listOf(
            Triple(HomeTab.EDIT, "Studio", Icons.Rounded.ContentCut),
            Triple(HomeTab.TEMPLATE, "Template", Icons.Rounded.AutoAwesome),
            Triple(HomeTab.LIBRARY, "Pustaka", Icons.Rounded.PhotoLibrary),
            Triple(HomeTab.SETTINGS, "Setelan", Icons.Rounded.Settings),
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(DanteBg)) {
        val isWide = maxWidth >= 840.dp

        Scaffold(
            containerColor = DanteBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!isWide) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DanteSurface),
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = DanteLine)
                        NavigationBar(
                            containerColor = DanteSurface,
                            contentColor = DanteText,
                            windowInsets = WindowInsets.navigationBars.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                            ),
                            tonalElevation = 0.dp,
                        ) {
                            navItems.forEach { (tab, label, icon) ->
                                NavigationBarItem(
                                    selected = activeTab == tab,
                                    onClick = { viewModel.selectHomeTab(tab) },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = DanteOnCyan,
                                        selectedTextColor = DanteCyan,
                                        indicatorColor = DanteCyan,
                                        unselectedIconColor = DanteMuted,
                                        unselectedTextColor = DanteMuted,
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(
                        WindowInsets.statusBars.union(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                    ),
            ) {
                if (isWide) {
                    NavigationRail(
                        containerColor = DanteSurface,
                        contentColor = DanteText,
                        header = {
                            Box(
                                modifier = Modifier
                                    .padding(vertical = 12.dp)
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(DanteCyan),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCut,
                                    contentDescription = "Dante Cut",
                                    tint = DanteOnCyan,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        windowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start),
                    ) {
                        navItems.forEach { (tab, label, icon) ->
                            NavigationRailItem(
                                selected = activeTab == tab,
                                onClick = { viewModel.selectHomeTab(tab) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = DanteOnCyan,
                                    selectedTextColor = DanteCyan,
                                    indicatorColor = DanteCyan,
                                    unselectedIconColor = DanteMuted,
                                    unselectedTextColor = DanteMuted,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = DanteLine)
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            when (activeTab) {
                HomeTab.EDIT -> EditDashboardTab(
                    projects = projects,
                    exports = exports,
                    onNewProject = {
                        pendingTemplate = null
                        pendingTool = null
                        launchGalleryForProject()
                    },
                    onPickFromFiles = {
                        pendingTemplate = null
                        pendingTool = null
                        launchFilesForProject()
                    },
                    onOpenTemplates = { viewModel.selectHomeTab(HomeTab.TEMPLATE) },
                    onQuickTool = { tool ->
                        pendingTemplate = null
                        pendingTool = tool
                        if (tool == EditorTool.AUDIO) launchFilesForProject() else launchGalleryForProject()
                    },
                    onOpenProject = { viewModel.openProject(it.id) },
                    onRenameProject = {
                        renameTarget = it
                        renameText = it.name
                    },
                    onDuplicateProject = { viewModel.duplicateProject(it.id) },
                    onDeleteProject = { deleteTarget = it },
                )

                HomeTab.TEMPLATE -> TemplateTab(
                    onUseTemplate = { tpl ->
                        pendingTemplate = tpl
                        pendingTool = null
                        launchGalleryForProject()
                    },
                    onTrySample = { tpl ->
                        viewModel.createSampleProjectFromTemplate(tpl)
                    },
                )

                HomeTab.LIBRARY -> MediaLibraryTab(
                    media = media,
                    onImportGallery = ::launchGalleryForLibrary,
                    onImportFiles = ::launchFilesForLibrary,
                    onCreateProjectFromAsset = { viewModel.createProjectFromMediaAsset(it) },
                    onDelete = { viewModel.deleteMediaAsset(it.id) },
                )

                HomeTab.SETTINGS -> SettingsTab(
                    defaultFps = settings.defaultFps,
                    autoSnap = settings.autoSnap,
                    haptic = settings.hapticFeedback,
                    trimAudioToVideo = settings.trimAudioToVideo,
                    rpcState = rpcState,
                    onChangeFps = { fps -> viewModel.updateSettings { it.copy(defaultFps = fps) } },
                    onToggleSnap = { v -> viewModel.updateSettings { it.copy(autoSnap = v) } },
                    onToggleHaptic = { v -> viewModel.updateSettings { it.copy(hapticFeedback = v) } },
                    onToggleTrimAudio = { v -> viewModel.updateSettings { it.copy(trimAudioToVideo = v) } },
                    onToggleRpc = viewModel::toggleLocalRpcServer,
                    onNotify = viewModel::showToast,
                )
            }

                    if (isBusy) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DanteSurface)
                                    .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
                                    .padding(24.dp),
                            ) {
                                CircularProgressIndicator(color = DanteCyan, strokeWidth = 2.5.dp)
                                Text("Memproses media…", color = DanteText, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = DanteSurface,
            title = { Text("Ubah Nama Proyek", color = DanteText) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Nama proyek") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameProject(target.id, renameText)
                    renameTarget = null
                }) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Batal") }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = DanteSurface,
            title = { Text("Hapus Proyek?", color = DanteText) },
            text = { Text("Proyek \"${target.name}\" dan susunan timeline akan dihapus permanen.", color = DanteMuted) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = DanteDanger, contentColor = DanteOnCyan),
                    onClick = {
                        viewModel.deleteProject(target.id)
                        deleteTarget = null
                    },
                ) { Text("Hapus") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun EditDashboardTab(
    projects: List<ProjectEntity>,
    exports: List<ExportJobEntity>,
    onNewProject: () -> Unit,
    onPickFromFiles: () -> Unit,
    onOpenTemplates: () -> Unit,
    onQuickTool: (EditorTool) -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onRenameProject: (ProjectEntity) -> Unit,
    onDuplicateProject: (ProjectEntity) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit,
) {
    val quickTools = remember {
        listOf(
            Triple("Pangkas", Icons.Rounded.ContentCut, EditorTool.TRIM),
            Triple("Kecepatan", Icons.Rounded.Speed, EditorTool.SPEED),
            Triple("Filter", Icons.Rounded.FilterVintage, EditorTool.FILTER),
            Triple("Teks", Icons.Rounded.TextFields, EditorTool.TEXT),
            Triple("EQ Audio", Icons.Rounded.GraphicEq, EditorTool.AUDIO),
            Triple("Voice-Over", Icons.Rounded.Mic, EditorTool.VOICEOVER),
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wideGrid = maxWidth >= 680.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Compact Concat-style studio header bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DanteSurface)
                        .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(DanteCyan),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ContentCut,
                                contentDescription = "Dante Cut",
                                tint = DanteOnCyan,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "Dante Cut",
                                style = MaterialTheme.typography.titleLarge,
                                color = DanteText,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = "Studio NLE • Lokal & Offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = DanteMuted,
                            )
                        }
                    }
                    DanteBadge("LOCAL-FIRST")
                }
            }

            // Sharp studio hero banner + primary NLE actions
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (wideGrid) 136.dp else 140.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, DanteLine, RoundedCornerShape(8.dp)),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.hero_dantecut_studio_1798491810544),
                        contentDescription = "Latar studio Dante Cut",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(DanteBg.copy(alpha = 0.94f), DanteBg.copy(alpha = 0.62f)),
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "RUANG KERJA VIDEO",
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteCyan,
                            fontWeight = FontWeight.Bold,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Edit presisi tanpa watermark",
                                style = MaterialTheme.typography.headlineMedium,
                                color = DanteText,
                            )
                            Text(
                                text = "Timeline multi-trek, inspector real-time, ekspor hingga 4K HEVC.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DanteText.copy(alpha = 0.78f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Primary Action Strip (sharp rectangular studio buttons)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onNewProject,
                            colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .weight(1.25f)
                                .height(54.dp)
                                .testTag("new_project_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Proyek Baru", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = onOpenTemplates,
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, DanteLine),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("open_templates_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Template", color = DanteText, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    OutlinedButton(
                        onClick = onPickFromFiles,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, DanteLine),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_files_button"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Impor dari File Manager (Video / Foto / Audio)", color = DanteText, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Quick Tools grid (3x2 phone, 6x1 wide)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ALAT CEPAT", style = MaterialTheme.typography.labelSmall, color = DanteMuted, fontWeight = FontWeight.Bold)
                    val perRow = if (wideGrid) 6 else 3
                    quickTools.chunked(perRow).forEach { rowTools ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowTools.forEach { (label, icon, tool) ->
                                QuickToolTile(
                                    label = label,
                                    icon = icon,
                                    onClick = { onQuickTool(tool) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Recent Projects with sharp 16:9 NLE cards
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("PROYEK TERBARU", style = MaterialTheme.typography.labelSmall, color = DanteMuted, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(DanteSurfaceAlt)
                                .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("${projects.size} proyek", style = MaterialTheme.typography.labelSmall, color = DanteText)
                        }
                    }
                    if (projects.isEmpty()) {
                        DanteEmptyHint(
                            title = "Belum ada proyek",
                            subtitle = "Ketuk Proyek Baru untuk memilih klip dari galeri atau pengelola file.",
                            icon = { Icon(Icons.Rounded.Movie, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(30.dp)) },
                        )
                    } else if (wideGrid) {
                        projects.chunked(3).forEach { rowProjects ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowProjects.forEach { project ->
                                    ProjectCard(
                                        project = project,
                                        onOpen = { onOpenProject(project) },
                                        onRename = { onRenameProject(project) },
                                        onDuplicate = { onDuplicateProject(project) },
                                        onDelete = { onDeleteProject(project) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - rowProjects.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(projects, key = { it.id }) { project ->
                                ProjectCard(
                                    project = project,
                                    onOpen = { onOpenProject(project) },
                                    onRename = { onRenameProject(project) },
                                    onDuplicate = { onDuplicateProject(project) },
                                    onDelete = { onDeleteProject(project) },
                                    modifier = Modifier.width(204.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Recent Exports
            if (exports.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("RIWAYAT EKSPOR", style = MaterialTheme.typography.labelSmall, color = DanteMuted, fontWeight = FontWeight.Bold)
                        exports.take(4).forEach { job ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(DanteSurface)
                                    .border(1.dp, DanteLine, RoundedCornerShape(6.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(job.projectName, style = MaterialTheme.typography.titleMedium, color = DanteText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${job.resolutionLabel} · ${job.message}", style = MaterialTheme.typography.labelSmall, color = DanteMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (job.status == "running") {
                                        LinearProgressIndicator(
                                            progress = { job.progress.coerceIn(0f, 1f) },
                                            color = DanteCyan,
                                            trackColor = DanteLine,
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickToolTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(68.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(DanteSurface)
            .border(1.dp, DanteLine, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = DanteCyan, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = DanteText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProjectCard(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DanteSurface)
            .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp)
                .background(Color(0xFF0A0B0D)),
        ) {
            if (!project.thumbnailUri.isNullOrBlank()) {
                AsyncImage(
                    model = project.thumbnailUri,
                    contentDescription = project.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = DanteMuted,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, DanteLine.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = TimelineEngine.formatDurationShort(project.durationUs),
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteText,
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                val shortSide = minOf(project.width, project.height)
                Text(
                    text = "${shortSide}p",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteCyan,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = DanteLine)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 4.dp, bottom = 4.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = DanteText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${project.height}p · ${project.fpsNum}fps",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                    maxLines = 1,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Opsi proyek", tint = DanteMuted)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = DanteSurfaceAlt,
                ) {
                    DropdownMenuItem(
                        text = { Text("Ubah Nama", color = DanteText) },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, tint = DanteText) },
                        onClick = { menuExpanded = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text("Duplikat", color = DanteText) },
                        leadingIcon = { Icon(Icons.Rounded.FileCopy, contentDescription = null, tint = DanteText) },
                        onClick = { menuExpanded = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus", color = DanteDanger) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = DanteDanger) },
                        onClick = { menuExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaLibraryTab(
    media: List<MediaAssetEntity>,
    onImportGallery: () -> Unit,
    onImportFiles: () -> Unit,
    onCreateProjectFromAsset: (MediaAssetEntity) -> Unit,
    onDelete: (MediaAssetEntity) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Pustaka Media", style = MaterialTheme.typography.headlineMedium, color = DanteText)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onImportGallery,
                        colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("library_import_gallery"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Galeri")
                    }
                    OutlinedButton(
                        onClick = onImportFiles,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, DanteLine),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("library_import_files"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("File / Audio", color = DanteText)
                    }
                }
            }
        }
        if (media.isEmpty()) {
            item {
                DanteEmptyHint(
                    title = "Pustaka masih kosong",
                    subtitle = "Pilih video, foto, atau audio (MP3/M4A/WAV) dari Galeri maupun File Manager HP Anda.",
                    icon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(30.dp)) },
                )
            }
        } else {
            items(media, key = { it.id }) { asset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(DanteSurface)
                        .border(1.dp, DanteLine, RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(DanteSurfaceAlt),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (asset.kind == "AUDIO") {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = DanteCyan)
                        } else {
                            AsyncImage(
                                model = asset.uri,
                                contentDescription = asset.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(asset.displayName, color = DanteText, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${asset.kind} · ${TimelineEngine.formatDurationShort(asset.durationUs)}" +
                                if (asset.width > 0) " · ${asset.width}×${asset.height}" else "",
                            color = DanteMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    TextButton(
                        onClick = { onCreateProjectFromAsset(asset) },
                        modifier = Modifier.testTag("library_edit_asset_${asset.id}"),
                    ) {
                        Text("Edit", color = DanteCyan, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = { onDelete(asset) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Hapus media", tint = DanteMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    defaultFps: Int,
    autoSnap: Boolean,
    haptic: Boolean,
    trimAudioToVideo: Boolean,
    rpcState: com.example.engine.LocalRpcState,
    onChangeFps: (Int) -> Unit,
    onToggleSnap: (Boolean) -> Unit,
    onToggleHaptic: (Boolean) -> Unit,
    onToggleTrimAudio: (Boolean) -> Unit,
    onToggleRpc: (Boolean) -> Unit,
    onNotify: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Pengaturan Studio", style = MaterialTheme.typography.headlineMedium, color = DanteText)
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(DanteSurface)
                    .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Frame Rate Default", style = MaterialTheme.typography.titleMedium, color = DanteText)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(24, 30, 60).forEach { fps ->
                        FilterChip(
                            selected = defaultFps == fps,
                            onClick = { onChangeFps(fps) },
                            label = { Text("${fps}fps") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DanteCyan,
                                selectedLabelColor = DanteOnCyan,
                                containerColor = DanteSurfaceAlt,
                                labelColor = DanteText,
                            ),
                        )
                    }
                }
            }
        }
        item {
            SettingToggleCard(
                title = "Snap Magnetik Otomatis",
                subtitle = "Menempelkan playhead dan potongan klip ke batas klip terdekat.",
                checked = autoSnap,
                onCheckedChange = onToggleSnap,
            )
        }
        item {
            SettingToggleCard(
                title = "Umpan Balik Getar Saat Snap",
                subtitle = "Hanya bergetar satu kali ketika melewati titik snap.",
                checked = haptic,
                onCheckedChange = onToggleHaptic,
            )
        }
        item {
            SettingToggleCard(
                title = "Potong Audio ke Durasi Video",
                subtitle = "Otomatis memotong musik latar saat video utama berakhir saat ekspor.",
                checked = trimAudioToVideo,
                onCheckedChange = onToggleTrimAudio,
            )
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(DanteSurface)
                    .border(1.dp, if (rpcState.running) DanteCyan.copy(alpha = 0.5f) else DanteLine, RoundedCornerShape(8.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Server JSON-RPC Lokal (Automasi)", style = MaterialTheme.typography.titleMedium, color = DanteText)
                        Text(
                            "Khusus loopback 127.0.0.1 dengan token sesi (tidak terbuka ke Wi-Fi/internet).",
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteMuted,
                        )
                    }
                    Switch(
                        checked = rpcState.running,
                        onCheckedChange = onToggleRpc,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DanteOnCyan,
                            checkedTrackColor = DanteCyan,
                        ),
                    )
                }
                if (rpcState.running) {
                    Text(
                        text = "Endpoint: ${rpcState.endpointUrl}\nPermintaan: ${rpcState.requestCount}" +
                            (rpcState.lastMethod?.let { " • Terakhir: $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = DanteCyan,
                    )
                    OutlinedButton(
                        onClick = {
                            val curl = """curl -X POST ${rpcState.endpointUrl} -H "Authorization: Bearer ${rpcState.token}" -H "Content-Type: application/json" -d '{"jsonrpc":"2.0","id":1,"method":"project.info"}'"""
                            clipboard.setText(AnnotatedString(curl))
                            onNotify("Perintah curl JSON-RPC disalin ke clipboard.")
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("copy_rpc_curl_button"),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Salin Contoh Perintah cURL + Token", color = DanteText)
                    }
                }
                rpcState.error?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = DanteDanger)
                }
            }
        }
    }
}

@Composable
private fun SettingToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(DanteSurface)
            .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = DanteText)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = DanteMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = DanteOnCyan,
                checkedTrackColor = DanteCyan,
            ),
        )
    }
}
