package com.supto.manager

import android.net.Uri
import android.graphics.Bitmap
import android.util.Size
import java.util.concurrent.atomic.AtomicBoolean
import android.content.Intent
import android.provider.MediaStore
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private val Navy = Color(0xFF17233B)
private val Blue = Color(0xFF3867E8)
private val Page = Color(0xFFF5F7FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SuptoApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuptoApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("supto_manager", android.content.Context.MODE_PRIVATE) }
    var treeUri by remember { mutableStateOf(prefs.getString("tree_uri", null)?.let { Uri.parse(it) }) }
    var current by remember { mutableStateOf<DocumentFile?>(null) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var grid by remember { mutableStateOf(true) }
    var sortMode by remember { mutableStateOf("Name") }
    var sortMenu by remember { mutableStateOf(false) }
    val selectedUris = remember { mutableStateListOf<String>() }
    val selectedMediaUris = remember { mutableStateListOf<String>() }
    var clipboard by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var clipboardCut by remember { mutableStateOf(false) }
    var pasteBusy by remember { mutableStateOf(false) }
    var pasteStatus by remember { mutableStateOf<String?>(null) }
    var pasteCancel by remember { mutableStateOf<AtomicBoolean?>(null) }
    val appScope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("Home") }
    var refresh by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var detailsTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var previewTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var playerUri by remember { mutableStateOf<Uri?>(null) }
    var playerTitle by remember { mutableStateOf("") }
    var bulkDeleteDialog by remember { mutableStateOf(false) }
    var bulkDeleteBusy by remember { mutableStateOf(false) }
    var metadataBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var mediaItems by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var permissionDenied by remember { mutableStateOf(false) }
    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    val favoriteUris = remember { mutableStateListOf<String>().apply { addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet()) } }
    LaunchedEffect(treeUri) {
        val saved = treeUri
        if (saved != null) {
            val hasPersistedGrant = context.contentResolver.persistedUriPermissions.any { it.uri == saved && it.isReadPermission }
            val canOpenTree = hasPersistedGrant && runCatching { DocumentFile.fromTreeUri(context, saved)?.exists() == true }.getOrDefault(false)
            if (!canOpenTree) {
                treeUri = null
                current = null
                prefs.edit().remove("tree_uri").apply()
                notice = "Saved folder access expired. Please select the folder again."
            }
        }
    }
    val recentUris = remember { mutableStateListOf<String>().apply { addAll((prefs.getString("recent", "") ?: "").split("|").filter { it.isNotBlank() }.take(12)) } }
    LaunchedEffect(favoriteUris.toList(), recentUris.toList()) {
        val favoriteSnapshot = favoriteUris.toList()
        val recentSnapshot = recentUris.toList()
        val valid = withContext(Dispatchers.IO) {
            fun isAvailable(raw: String): Boolean = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(raw))?.exists() == true }.getOrDefault(false)
            Pair(favoriteSnapshot.filter(::isAvailable).distinct(), recentSnapshot.filter(::isAvailable).distinct().take(12))
        }
        if (favoriteUris.toList() != valid.first) { favoriteUris.clear(); favoriteUris.addAll(valid.first); prefs.edit().putStringSet("favorites", valid.first.toSet()).apply() }
        if (recentUris.toList() != valid.second) { recentUris.clear(); recentUris.addAll(valid.second); prefs.edit().putString("recent", valid.second.joinToString("|")).apply() }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val activeCategory = category
        val permissions = activeCategory?.let { mediaPermissions(it) }.orEmpty()
        val hasAnyAccess = permissions.isEmpty() || permissions.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        permissionDenied = !hasAnyAccess
        if (hasAnyAccess) mediaItems = loadMedia(context, activeCategory)
    }
    val manageAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, 3) }
            treeUri = uri
            prefs.edit().putString("tree_uri", uri.toString()).apply()
            current = DocumentFile.fromTreeUri(context, uri)
            tab = "Browse"
            refresh++
        }
    }
    val hasAllFilesAccess = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
    val root = remember(treeUri, refresh, hasAllFilesAccess) { treeUri?.let { DocumentFile.fromTreeUri(context, it) } ?: if (hasAllFilesAccess) DocumentFile.fromFile(Environment.getExternalStorageDirectory()) else null }
    val requestStorageAccess: () -> Unit = { if (Build.VERSION.SDK_INT >= 30 && !hasAllFilesAccess) { val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName)); runCatching { manageAccessLauncher.launch(intent) }.onFailure { manageAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } } else picker.launch(treeUri) }
    val folder = current ?: root
    val files = remember(folder, refresh, sortMode) {
        val all = runCatching { folder?.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
        when (sortMode) {
            "Type" -> all.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name?.substringAfterLast('.', "").orEmpty().lowercase() }.thenBy { it.name?.lowercase().orEmpty() })
            "Largest" -> all.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenByDescending { it.length() })
            "Newest" -> all.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenByDescending { it.lastModified() })
            "Oldest" -> all.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.lastModified() })
            else -> all.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name?.lowercase().orEmpty() })
        }
    }
    val shown = files.filter { !it.name.orEmpty().startsWith(".supto_trash_") && it.name.orEmpty().contains(search, ignoreCase = true) }
    LaunchedEffect(category, tab, refresh) {
        if (tab == "Browse" && category != null) {
            val permissions = mediaPermissions(category!!)
            if (permissions.isEmpty()) {
                permissionDenied = false
                mediaItems = loadMedia(context, category)
            } else {
                val hasAnyAccess = permissions.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
                if (hasAnyAccess) { permissionDenied = false; mediaItems = loadMedia(context, category) }
                else {
                    permissionDenied = true
                    mediaPermissionLauncher.launch(permissions.toTypedArray())
                }
            }
        }
    }
    val filteredMedia = remember(mediaItems, search, sortMode) {
        val matched = mediaItems.filter { it.name.contains(search, true) }
        when (sortMode) {
            "Name" -> matched.sortedBy { it.name.lowercase() }
            "Largest" -> matched.sortedByDescending { it.size }
            "Oldest" -> matched.sortedBy { it.dateModified }
            "Newest" -> matched.sortedByDescending { it.dateModified }
            "Type" -> matched.sortedWith(compareBy<MediaEntry> { it.mime.substringBefore("/") }.thenBy { it.name.lowercase() })
            else -> matched
        }
    }
    LaunchedEffect(current) { selectedUris.clear() }
    LaunchedEffect(search, files) {
        val visibleUris = files.filter { !it.name.orEmpty().startsWith(".supto_trash_") && it.name.orEmpty().contains(search, ignoreCase = true) }.map { it.uri.toString() }.toSet()
        selectedUris.retainAll(visibleUris)
    }
    LaunchedEffect(category) { selectedMediaUris.clear() }
    LaunchedEffect(search, mediaItems) {
        val visibleUris = mediaItems.filter { it.name.contains(search, true) }.map { it.uri.toString() }.toSet()
        selectedMediaUris.retainAll(visibleUris)
    }

    MaterialTheme(colorScheme = if (darkMode) darkColorScheme(primary = Color(0xFF9DB5FF), background = Color(0xFF10131A), surface = Color(0xFF1B202B)) else lightColorScheme(primary = Blue, background = Page, surface = Color.White)) {
        Scaffold(
            containerColor = if (darkMode) Color(0xFF10131A) else Page,
            topBar = {
                TopAppBar(
                    title = { Column { Text("Supto Manager", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold); Text("Your files, your control.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) } },
                    actions = {
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, "Sort files") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                listOf("Name", "Type", "Largest", "Newest", "Oldest").forEach { mode ->
                                    DropdownMenuItem(text = { Text(mode) }, onClick = { sortMode = mode; sortMenu = false })
                                }
                            }
                        }
                        IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, "Refresh files") }
                        IconButton(onClick = { grid = !grid }) { Icon(if (grid) Icons.Default.ViewList else Icons.Default.GridView, "Change layout") }
                        IconButton(onClick = { darkMode = !darkMode; prefs.edit().putBoolean("dark_mode", darkMode).apply() }) { Icon(if (darkMode) Icons.Default.LightMode else Icons.Default.DarkMode, "Toggle dark mode") }
                        IconButton(onClick = { picker.launch(treeUri) }) { Icon(Icons.Default.FolderOpen, "Select folder") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    listOf("Home", "Browse", "Tools").forEach { item ->
                        NavigationBarItem(selected = tab == item, onClick = { tab = item; if (item == "Home") { current = root; category = null } else if (item == "Browse") category = null }, icon = {
                            Icon(when(item) { "Home" -> Icons.Default.Home; "Browse" -> Icons.Default.Folder; else -> Icons.Default.Dashboard }, item)
                        }, label = { Text(item) })
                    }
                }
            },
            floatingActionButton = {
                if (tab == "Browse" && folder != null) FloatingActionButton(onClick = { dialog = true }, containerColor = Blue, contentColor = Color.White) {
                    Icon(Icons.Default.CreateNewFolder, "New folder")
                }
            }
        ) { padding ->
            when (tab) {
                "Home" -> HomeScreen(Modifier.padding(padding), root, root != null, favoriteUris.toList(), recentUris.toList(), requestStorageAccess, { tab = "Browse"; current = root }, { result -> if (result.isDirectory) { current = result; tab = "Browse" } else launchDocument(context, result, false) }, { chosen -> category = chosen; search = ""; tab = "Browse"; current = root; if (chosen in listOf("Documents", "Archives", "Downloads") && Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) requestStorageAccess() })
                "Tools" -> ToolsScreen(Modifier.padding(padding), files, folder, context) { refresh++ }
                else -> Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current != null && current != root) IconButton(onClick = { current = current?.parentFile; search = "" }) { Icon(Icons.Default.ArrowBack, "Back") }
                        Text(category ?: folder?.name ?: "Browse files", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${if (category != null) filteredMedia.size else shown.size} items", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search files and folders") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    Spacer(Modifier.height(12.dp))
                    if (category == null && selectedUris.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selectedUris.size} selected", fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { selectedUris.clear(); selectedUris.addAll(shown.map { it.uri.toString() }) }) { Text("Select all") }
                            TextButton(onClick = { val old = selectedUris.toSet(); selectedUris.clear(); selectedUris.addAll(shown.filter { it.uri.toString() !in old }.map { it.uri.toString() }) }) { Text("Invert") }
                            TextButton(onClick = { val picked = files.filter { it.uri.toString() in selectedUris && it.isFile }; if (picked.isEmpty()) notice = "Select at least one file to share" else launchDocumentsShare(context, picked) }) { Text("Share") }
                            TextButton(onClick = { selectedUris.forEach { if (!favoriteUris.contains(it)) favoriteUris.add(it) }; prefs.edit().putStringSet("favorites", favoriteUris.toSet()).apply(); selectedUris.clear(); notice = "Added to favorites" }) { Text("Favorite") }
                            TextButton(onClick = { bulkDeleteDialog = true }) { Text("Delete") }
                            TextButton(onClick = { clipboard = files.filter { it.uri.toString() in selectedUris }; clipboardCut = false; selectedUris.clear(); notice = "Copied to clipboard" }) { Text("Copy") }
                            TextButton(onClick = { clipboard = files.filter { it.uri.toString() in selectedUris }; clipboardCut = true; selectedUris.clear(); notice = "Ready to move" }) { Text("Cut") }
                            TextButton(onClick = { selectedUris.clear() }) { Text("Cancel") }
                        }
                    }
                    if (category == null && clipboard.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${clipboard.size} item(s) ready", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Button(enabled = folder != null && !pasteBusy, onClick = {
                                val destination = folder!!
                                val sources = clipboard.toList()
                                val isCut = clipboardCut
                                pasteBusy = true
                                val pasteCancelFlag = AtomicBoolean(false)
                                pasteCancel = pasteCancelFlag
                                appScope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val created = mutableListOf<DocumentFile>()
                                            try {
                                                sources.forEach { source ->
                                                    check(!pasteCancelFlag.get()) { "Operation cancelled" }
                                                    pasteStatus = "Copying: " + (source.name ?: "item")
                                                    require(source.uri != destination.uri) { "Cannot paste a folder into itself" }
                                                    require(!(source.isDirectory && isDescendant(destination, source))) { "Cannot move a folder into its own subfolder" }
                                                    created.add(copyDocument(context, source, destination, pasteCancelFlag))
                                                }
                                                if (isCut) {
                                                    val failedDeletes = sources.count { !deleteTree(it) }
                                                    if (failedDeletes > 0) "Copied safely, but could not remove $failedDeletes original item(s)"
                                                    else "Move completed"
                                                } else "Paste completed"
                                            } catch (e: Exception) {
                                                created.asReversed().forEach { runCatching { deleteTree(it) } }
                                                throw e
                                            }
                                        }
                                    }
                                    notice = result.fold({ it }, { "Paste failed; originals were kept: ${it.message}" })
                                    if (result.isSuccess) { clipboard = emptyList(); clipboardCut = false; refresh++ }
                                    pasteStatus = null
                                    pasteCancel = null
                                    pasteBusy = false
                                }
                            }) { Text(if (pasteBusy) "Working…" else "Paste here") }
                        }
                        if (pasteBusy) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(pasteStatus ?: "Copying files…", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { pasteCancel?.set(true) }) { Text("Cancel") }
                            }
                        }
                    }
                    if (category != null) {
                        if (selectedMediaUris.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                                Text("${selectedMediaUris.size} selected", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
                                TextButton(onClick = { selectedMediaUris.clear() }) { Text("Clear") }
                                TextButton(onClick = { selectedMediaUris.clear(); selectedMediaUris.addAll(filteredMedia.map { it.uri.toString() }) }) { Text("Select all") }
                                TextButton(onClick = { filteredMedia.forEach { val key = it.uri.toString(); if (key in selectedMediaUris) selectedMediaUris.remove(key) else selectedMediaUris.add(key) } }) { Text("Invert") }
                                TextButton(onClick = {
                                    val chosen = filteredMedia.filter { it.uri.toString() in selectedMediaUris }
                                    val uris = chosen.map { it.uri }
                                    if (uris.isNotEmpty()) {
                                        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                            type = "*/*"
                                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                            clipData = android.content.ClipData.newUri(context.contentResolver, chosen.first().name, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) } }
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching { context.startActivity(Intent.createChooser(intent, "Share selected files")) }.onFailure { notice = "Could not share selected files" }
                                    }
                                }) { Text("Share") }
                            }
                        }
                        Text("${filteredMedia.size} items  ·  Sorted by $sortMode", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        when {
                            permissionDenied -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Permission needed", fontWeight = FontWeight.SemiBold)
                                    Text("Allow access to show your files.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Button(onClick = { mediaPermissionLauncher.launch(mediaPermissions(category!!).toTypedArray()) }) { Text("Grant permission") }
                                }
                            }
                            filteredMedia.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(if (search.isBlank()) "No ${category!!.lowercase()} found" else "No matching files", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            grid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(filteredMedia, key = { it.uri.toString() }) { item -> MediaCard(item, item.uri.toString() in selectedMediaUris, { if (selectedMediaUris.isNotEmpty()) { if (item.uri.toString() in selectedMediaUris) selectedMediaUris.remove(item.uri.toString()) else selectedMediaUris.add(item.uri.toString()) } else if (item.mime.startsWith("audio/") || item.mime.startsWith("video/")) { playerUri = item.uri; playerTitle = item.name } else openMedia(context, item) }, { if (item.uri.toString() in selectedMediaUris) selectedMediaUris.remove(item.uri.toString()) else selectedMediaUris.add(item.uri.toString()) }) }
                            }
                            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp)) {
                                items(filteredMedia, key = { it.uri.toString() }) { item -> MediaRow(item, item.uri.toString() in selectedMediaUris, { if (selectedMediaUris.isNotEmpty()) { if (item.uri.toString() in selectedMediaUris) selectedMediaUris.remove(item.uri.toString()) else selectedMediaUris.add(item.uri.toString()) } else if (item.mime.startsWith("audio/") || item.mime.startsWith("video/")) { playerUri = item.uri; playerTitle = item.name } else openMedia(context, item) }, { if (item.uri.toString() in selectedMediaUris) selectedMediaUris.remove(item.uri.toString()) else selectedMediaUris.add(item.uri.toString()) }) }
                            }
                        }
                    } else when {
                        folder == null -> EmptyState(Modifier.weight(1f)) { picker.launch(treeUri) }
                        shown.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text(if (search.isBlank()) "This folder is empty" else "No matching files", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        grid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(shown, key = { it.uri.toString() }) { f -> FileCard(f, { if (selectedUris.isNotEmpty()) { if (f.uri.toString() in selectedUris) selectedUris.remove(f.uri.toString()) else selectedUris.add(f.uri.toString()) } else if (f.isDirectory) { current = f; search = "" } else { val ext = f.name?.substringAfterLast('.', "")?.lowercase(); if (ext in setOf("jpg","jpeg","png","gif","webp","bmp","heic")) previewTarget = f else if (ext in setOf("mp3","wav","m4a","aac","ogg","flac","opus","mp4","mkv","mov","webm","3gp")) { playerUri = f.uri; playerTitle = f.name.orEmpty() } else launchDocument(context, f, false); recentUris.remove(f.uri.toString()); recentUris.add(0, f.uri.toString()); while (recentUris.size > 12) recentUris.removeAt(recentUris.lastIndex); prefs.edit().putString("recent", recentUris.joinToString("|")).apply() } }, { deleteTarget = f }, { renameTarget = f; renameValue = f.name.orEmpty() }, { detailsTarget = f }, { toggleFavorite(f, favoriteUris, prefs) }, f.uri.toString() in selectedUris, { if (f.uri.toString() in selectedUris) selectedUris.remove(f.uri.toString()) else selectedUris.add(f.uri.toString()) }) }
                        }
                        else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp)) {
                            items(shown, key = { it.uri.toString() }) { f -> FileRow(f, { if (selectedUris.isNotEmpty()) { if (f.uri.toString() in selectedUris) selectedUris.remove(f.uri.toString()) else selectedUris.add(f.uri.toString()) } else if (f.isDirectory) { current = f; search = "" } else { val ext = f.name?.substringAfterLast('.', "")?.lowercase(); if (ext in setOf("jpg","jpeg","png","gif","webp","bmp","heic")) previewTarget = f else if (ext in setOf("mp3","wav","m4a","aac","ogg","flac","opus","mp4","mkv","mov","webm","3gp")) { playerUri = f.uri; playerTitle = f.name.orEmpty() } else launchDocument(context, f, false); recentUris.remove(f.uri.toString()); recentUris.add(0, f.uri.toString()); while (recentUris.size > 12) recentUris.removeAt(recentUris.lastIndex); prefs.edit().putString("recent", recentUris.joinToString("|")).apply() } }, { deleteTarget = f }, { renameTarget = f; renameValue = f.name.orEmpty() }, { detailsTarget = f }, { toggleFavorite(f, favoriteUris, prefs) }, f.uri.toString() in selectedUris, { if (f.uri.toString() in selectedUris) selectedUris.remove(f.uri.toString()) else selectedUris.add(f.uri.toString()) }) }
                        }
                    }
                }
            }
            if (dialog) AlertDialog(
                onDismissRequest = { dialog = false },
                title = { Text("Create folder") },
                text = { OutlinedTextField(folderName, { folderName = it }, label = { Text("Folder name") }, singleLine = true) },
                confirmButton = { TextButton(enabled = !metadataBusy, onClick = {
                    val name = folderName.trim()
                    if (!isSafeItemName(name)) { notice = "Enter a valid folder name (no /, \\, or reserved names)"; dialog = false }
                    else {
                        val destination = folder
                        dialog = false
                        metadataBusy = true
                        appScope.launch {
                            val created = withContext(Dispatchers.IO) { runCatching { destination?.let { it.findFile(name) == null && it.createDirectory(name) != null } == true }.getOrDefault(false) }
                            metadataBusy = false
                            if (created) { refresh++; notice = "Folder created" } else notice = "Could not create folder; check folder access and name"
                        }
                    }
                    folderName = ""
                }) { Text(if (metadataBusy) "Working…" else "Create") } },
                dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancel") } }
            )
            playerUri?.let { uri -> MediaPlayerDialog(uri = uri, title = playerTitle, onDismiss = { playerUri = null }) }
            previewTarget?.let { item ->
                AlertDialog(onDismissRequest = { previewTarget = null }, title = { Text(item.name ?: "Preview") },
                    text = { AsyncImage(model = item.uri, contentDescription = item.name, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) },
                    confirmButton = { TextButton(onClick = { launchDocument(context, item, false); previewTarget = null }) { Text("Open with app") } },
                    dismissButton = { TextButton(onClick = { previewTarget = null }) { Text("Close") } })
            }
            detailsTarget?.let { item ->
                AlertDialog(onDismissRequest = { detailsTarget = null }, title = { Text("File details") },
                    text = { Text("Name: ${item.name ?: "Unnamed"}\nType: ${item.type ?: if (item.isDirectory) "Folder" else "Unknown"}\nSize: ${if (item.isDirectory) "Folder" else humanSize(item.length())}\nModified: ${if (item.lastModified() > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.lastModified())) else "Unknown"}") },
                    confirmButton = { TextButton(onClick = { detailsTarget = null }) { Text("Close") } })
            }
            if (bulkDeleteDialog) {
                AlertDialog(
                    onDismissRequest = { bulkDeleteDialog = false },
                    title = { Text("Move selected items to Trash?") },
                    text = { Text("Selected items will be moved to Trash and can be restored later.") },
                    confirmButton = {
                        TextButton(
                            enabled = !bulkDeleteBusy,
                            onClick = {
                                val targets = files.filter { it.uri.toString() in selectedUris }
                                bulkDeleteBusy = true
                                bulkDeleteDialog = false
                                appScope.launch {
                                    val failed = withContext(Dispatchers.IO) { targets.count { item -> !moveToTrash(item) } }
                                    selectedUris.clear()
                                    refresh++
                                    notice = if (failed == 0) "Moved selected items to Trash" else "$failed item(s) could not be moved to Trash"
                                    bulkDeleteBusy = false
                                }
                            }
                        ) { Text(if (bulkDeleteBusy) "Working…" else "Move to Trash", color = Color(0xFFB3261E)) }
                    },
                    dismissButton = { TextButton(onClick = { bulkDeleteDialog = false }) { Text("Cancel") } }
                )
            }
            deleteTarget?.let { target ->
                AlertDialog(
                    onDismissRequest = { deleteTarget = null },
                    title = { Text("Delete item?") },
                    text = { Text("This item will be moved to Trash. You can restore it later from Storage tools.") },
                    confirmButton = { TextButton(enabled = !bulkDeleteBusy, onClick = {
                        deleteTarget = null
                        bulkDeleteBusy = true
                        appScope.launch {
                            val ok = withContext(Dispatchers.IO) { moveToTrash(target) }
                            if (ok) refresh++
                            notice = if (ok) "Moved to Trash" else "Could not move this item to Trash"
                            bulkDeleteBusy = false
                        }
                    }) { Text("Move to Trash", color = Color(0xFFB3261E)) } },
                    dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
                )
            }
            renameTarget?.let { target ->
                AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("Rename item") },
                    text = { OutlinedTextField(renameValue, { renameValue = it }, label = { Text("New name") }, singleLine = true) },
                    confirmButton = { TextButton(enabled = !metadataBusy, onClick = {
                        val name = renameValue.trim()
                        renameTarget = null
                        if (!isSafeItemName(name)) notice = "Enter a valid name (no /, \\, or reserved names)"
                        else {
                            metadataBusy = true
                            appScope.launch {
                                val renamed = withContext(Dispatchers.IO) { runCatching { val parent = target.parentFile; val collision = parent?.listFiles()?.any { it.uri != target.uri && it.name.equals(name, ignoreCase = true) } == true; !collision && target.renameTo(name) }.getOrDefault(false) }
                                metadataBusy = false
                                if (renamed) { refresh++; notice = "Renamed successfully" } else notice = "Could not rename; check folder access and duplicate names"
                            }
                        }
                    }) { Text(if (metadataBusy) "Working…" else "Rename") } },
                    dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } })
            }
            notice?.let { AlertDialog(onDismissRequest = { notice = null }, title = { Text("Supto Manager") }, text = { Text(it) }, confirmButton = { TextButton(onClick = { notice = null }) { Text("OK") } }) }
        }
    }
}

private data class MediaEntry(val uri: Uri, val name: String, val mime: String, val size: Long, val dateModified: Long)

private fun mediaPermissions(category: String): List<String> {
    if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return emptyList()
    if (Build.VERSION.SDK_INT >= 30 && category in listOf("Documents", "Archives", "Downloads")) return emptyList()
    if (Build.VERSION.SDK_INT >= 33) return when (category) {
        "Images" -> if (Build.VERSION.SDK_INT >= 34) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else listOf(Manifest.permission.READ_MEDIA_IMAGES)
        "Videos" -> if (Build.VERSION.SDK_INT >= 34) listOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else listOf(Manifest.permission.READ_MEDIA_VIDEO)
        "Audio" -> listOf(Manifest.permission.READ_MEDIA_AUDIO)
        else -> if (Build.VERSION.SDK_INT >= 34) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
    }
    return listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun loadMedia(context: android.content.Context, category: String?): List<MediaEntry> {
    val collection = when (category) {
        "Images" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        "Videos" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        "Audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Files.getContentUri("external")
    }
    val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
    val result = mutableListOf<MediaEntry>()
    runCatching {
        val selection = if (category == "Downloads" && Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?" else null
        val selectionArgs = if (category == "Downloads" && Build.VERSION.SDK_INT >= 29) arrayOf("Download/%") else null
        context.contentResolver.query(collection, projection, selection, selectionArgs, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: "Unnamed"
                val ext = name.substringAfterLast('.', "").lowercase()
                val ok = when (category) {
                    "Documents" -> ext in setOf("pdf","doc","docx","txt","rtf","xls","xlsx","ppt","pptx","csv","odt")
                    "Archives" -> ext in setOf("zip","rar","7z","tar","gz")
                    else -> true
                }
                if (ok) result.add(MediaEntry(Uri.withAppendedPath(collection, cursor.getLong(idCol).toString()), name, cursor.getString(mimeCol) ?: "*/*", cursor.getLong(sizeCol), cursor.getLong(modifiedCol)))
            }
        }
    }
    return result
}

private fun openMedia(context: android.content.Context, item: MediaEntry) {
    val intent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(item.uri, item.mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    runCatching { context.startActivity(intent) }
}

@Composable
private fun mediaThumbnail(item: MediaEntry): Bitmap? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val thumbnail by produceState<Bitmap?>(null, item.uri, item.mime) {
        if (item.mime.startsWith("video/") && Build.VERSION.SDK_INT >= 29) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(item.uri, Size(480, 320), null) }.getOrNull()
            }
        }
    }
    return thumbnail
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaCard(item: MediaEntry, selected: Boolean, click: () -> Unit, longClick: () -> Unit) {
    val thumbnail = mediaThumbnail(item)
    Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = click, onLongClick = longClick), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                when {
                    item.mime.startsWith("image/") -> AsyncImage(model = item.uri, contentDescription = item.name, modifier = Modifier.weight(1f).height(120.dp))
                    item.mime.startsWith("video/") && thumbnail != null -> AsyncImage(model = thumbnail, contentDescription = "Video thumbnail: ${item.name}", modifier = Modifier.weight(1f).height(120.dp))
                    else -> Box(Modifier.weight(1f).height(120.dp), contentAlignment = Alignment.Center) {
                        Icon(if (item.mime.startsWith("video/")) Icons.Default.VideoFile else if (item.mime.startsWith("audio/")) Icons.Default.AudioFile else Icons.Default.InsertDriveFile, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(42.dp))
                    }
                }
                Checkbox(checked = selected, onCheckedChange = { longClick() })
            }
            Spacer(Modifier.height(10.dp))
            Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            Text(humanSize(item.size) + "  ·  " + formatModified(item.dateModified), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaRow(item: MediaEntry, selected: Boolean, click: () -> Unit, longClick: () -> Unit) {
    val thumbnail = mediaThumbnail(item)
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = click, onLongClick = longClick).background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            item.mime.startsWith("image/") -> AsyncImage(model = item.uri, contentDescription = item.name, modifier = Modifier.size(56.dp))
            item.mime.startsWith("video/") && thumbnail != null -> AsyncImage(model = thumbnail, contentDescription = "Video thumbnail: ${item.name}", modifier = Modifier.size(56.dp))
            else -> Icon(if (item.mime.startsWith("video/")) Icons.Default.VideoFile else if (item.mime.startsWith("audio/")) Icons.Default.AudioFile else Icons.Default.InsertDriveFile, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(humanSize(item.size) + "  ·  " + formatModified(item.dateModified), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        Checkbox(checked = selected, onCheckedChange = { longClick() })
    }
    HorizontalDivider(color = Color(0xFFE9ECF2))
}

private fun matchesCategory(file: DocumentFile, category: String?): Boolean {
    if (category == null) return true
    if (file.isDirectory) return false
    val ext = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
    return when (category) {
        "Images" -> ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg")
        "Videos" -> ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")
        "Audio" -> ext in setOf("mp3", "wav", "m4a", "ogg", "flac", "aac")
        "Documents" -> ext in setOf("pdf", "doc", "docx", "txt", "xls", "xlsx", "ppt", "pptx", "rtf", "csv")
        "Downloads" -> true
        "Archives" -> ext in setOf("zip", "rar", "7z", "tar", "gz")
        else -> true
    }
}

private fun openFile(file: DocumentFile, openFolder: (DocumentFile) -> Unit) {
    if (file.isDirectory) openFolder(file)
}

@Composable
private fun HomeScreen(modifier: Modifier, root: DocumentFile?, connected: Boolean, favorites: List<String>, recent: List<String>, choose: () -> Unit, browse: () -> Unit, onResult: (DocumentFile) -> Unit, category: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember(root) { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(root, query) {
        if (query.isBlank()) { results = emptyList(); searching = false }
        else {
            searching = true
            kotlinx.coroutines.delay(250)
            val found = withContext(Dispatchers.IO) { searchTree(root, query.trim()) }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            results = found
            searching = false
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search files on this device") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { Icon(Icons.Default.Mic, null) },
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = Color.Transparent
            )
        )
        if (query.isNotBlank()) {
            Text(if (searching) "Searching…" else "${results.size} matching items", modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(results, key = { it.uri.toString() }) { item ->
                    ListItem(
                        headlineContent = { Text(item.name ?: "Unnamed", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(if (item.isDirectory) "Folder" else humanSize(item.length())) },
                        leadingContent = { Icon(if (item.isDirectory) Icons.Default.Folder else iconFor(item.name), null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { onResult(item) }
                    )
                }
            }
        } else {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val favoriteFiles = favorites.mapNotNull { uri -> runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(uri)) }.getOrNull()?.takeIf { it.exists() } }
        val recentFiles = recent.mapNotNull { uri -> runCatching { DocumentFile.fromSingleUri(ctx, Uri.parse(uri)) }.getOrNull()?.takeIf { it.exists() } }
        if (favoriteFiles.isNotEmpty()) { Text("Favorites", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); favoriteFiles.take(8).forEach { item -> ListItem(headlineContent = { Text(item.name ?: "File", maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(if (item.isDirectory) "Folder" else humanSize(item.length())) }, leadingContent = { Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary) }, modifier = Modifier.clickable { onResult(item) }) } }
        if (recentFiles.isNotEmpty()) { Text("Recent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); recentFiles.take(5).forEach { item -> ListItem(headlineContent = { Text(item.name ?: "File", maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(if (item.isDirectory) "Folder" else humanSize(item.length())) }, leadingContent = { Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary) }, modifier = Modifier.clickable { onResult(item) }) } }
        Spacer(Modifier.height(20.dp))
        Text("Categories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(12.dp))
        val categories = listOf(
            Triple("Images", Icons.Default.Image, Color(0xFFE8F0FE)),
            Triple("Videos", Icons.Default.VideoLibrary, Color(0xFFFCE8E6)),
            Triple("Audio", Icons.Default.AudioFile, Color(0xFFF3E8FD)),
            Triple("Documents", Icons.Default.Description, Color(0xFFE6F4EA)),
            Triple("Downloads", Icons.Default.Download, Color(0xFFFFF4E5)),
            Triple("Archives", Icons.Default.FolderZip, Color(0xFFE8EAED))
        )
        categories.chunked(3).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                group.forEach { (label, icon, tint) ->
                    Card(onClick = { category(label) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(48.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = Navy, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Smartphone, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("Internal storage", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.ChevronRight, null, tint = Color.Gray)
                }
                Spacer(Modifier.height(10.dp))
                Text(if (connected) "Storage access is ready" else "Connect storage to browse folders and manage files", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Button(onClick = if (connected) browse else choose, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Default.FolderOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (connected) "Open files" else "Set up storage access")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF2FF))) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Your files stay on your device", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text("No account or ads. You control file access.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        }
    }
}

private suspend fun searchTree(root: DocumentFile?, query: String): List<DocumentFile> {
    if (root == null) return emptyList()
    val found = mutableListOf<DocumentFile>()
    val pending = ArrayDeque<DocumentFile>()
    pending.add(root)
    var visited = 0
    while (pending.isNotEmpty() && visited < 5000 && found.size < 200) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val item = pending.removeFirst()
        visited++
        if (!item.name.orEmpty().startsWith(".supto_trash_")) {
            if (item.name.orEmpty().contains(query, ignoreCase = true)) found.add(item)
            if (item.isDirectory) runCatching { item.listFiles().forEach { pending.add(it) } }
        }
    }
    return found
}

@Composable
private fun FileCard(file: DocumentFile, click: () -> Unit, delete: () -> Unit, rename: () -> Unit, details: () -> Unit, favorite: () -> Unit, selected: Boolean, toggle: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Card(Modifier.fillMaxWidth().clickable { click() }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Color(0xFFE9EFFF), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (file.isDirectory) Icons.Default.Folder else iconFor(file.name), null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                if (!file.isDirectory) { IconButton(onClick = { launchDocument(context, file, false) }) { Icon(Icons.Default.OpenInNew, "Open") }; IconButton(onClick = { launchDocument(context, file, true) }) { Icon(Icons.Default.Share, "Share") } }
        Checkbox(checked = selected, onCheckedChange = { toggle() })
            }
            Spacer(Modifier.height(12.dp))
            Text(file.name ?: "Unnamed", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            Text(if (file.isDirectory) "Folder" else humanSize(file.length()), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { TextButton(onClick = details, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Info") }; TextButton(onClick = favorite, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("☆") }; TextButton(onClick = rename, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Rename") }; TextButton(onClick = delete, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Delete", color = Color(0xFFB3261E)) } }
        }
    }
}

@Composable
private fun FileRow(file: DocumentFile, click: () -> Unit, delete: () -> Unit, rename: () -> Unit, details: () -> Unit, favorite: () -> Unit, selected: Boolean, toggle: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable { click() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (file.isDirectory) Icons.Default.Folder else iconFor(file.name), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name ?: "Unnamed", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (file.isDirectory) "Folder" else humanSize(file.length()), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
        if (!file.isDirectory) { IconButton(onClick = { launchDocument(context, file, false) }) { Icon(Icons.Default.OpenInNew, "Open", tint = Color.Gray) }; IconButton(onClick = { launchDocument(context, file, true) }) { Icon(Icons.Default.Share, "Share", tint = Color.Gray) } }
        IconButton(onClick = details) { Icon(Icons.Default.Info, "Details", tint = Color.Gray) }
        IconButton(onClick = favorite) { Icon(Icons.Default.StarBorder, "Favorite", tint = Color.Gray) }
        Checkbox(checked = selected, onCheckedChange = { toggle() })
        IconButton(onClick = rename) { Icon(Icons.Default.Edit, "Rename", tint = Color.Gray) }
        IconButton(onClick = delete) { Icon(Icons.Default.DeleteOutline, "Delete", tint = Color.Gray) }
    }
    HorizontalDivider(color = Color(0xFFE9ECF2))
}

private fun toggleFavorite(file: DocumentFile, favorites: androidx.compose.runtime.snapshots.SnapshotStateList<String>, prefs: android.content.SharedPreferences) {
    val uri = file.uri.toString()
    if (uri in favorites) favorites.remove(uri) else favorites.add(uri)
    prefs.edit().putStringSet("favorites", favorites.toSet()).apply()
}

private fun launchDocument(context: android.content.Context, file: DocumentFile, share: Boolean) {
    val uri = file.uri
    val mime = file.type ?: context.contentResolver.getType(uri) ?: "*/*"
    val intent = if (share) Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, uri); clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri) } else Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, mime) }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(if (share) Intent.createChooser(intent, "Share file") else intent) }.onFailure { android.widget.Toast.makeText(context, "No compatible app found", android.widget.Toast.LENGTH_SHORT).show() }
}

private fun launchDocumentsShare(context: android.content.Context, files: List<DocumentFile>) {
    val uris = files.map { it.uri }
    if (uris.isEmpty()) return
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        clipData = android.content.ClipData.newUri(context.contentResolver, files.first().name, uris.first()).also { clip ->
            uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share files")) }
        .onFailure { android.widget.Toast.makeText(context, "No compatible app found", android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
private fun EmptyState(modifier: Modifier, choose: () -> Unit) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.FolderOff, null, tint = Color.Gray, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(12.dp)); Text("No folder selected", fontWeight = FontWeight.SemiBold)
        Text("Grant access to a folder to browse files.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp)); Button(onClick = choose) { Text("Choose folder") }
    }
}

@Composable
private fun ToolsScreen(modifier: Modifier, files: List<DocumentFile>, folder: DocumentFile?, context: android.content.Context, onChanged: () -> Unit) {
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cancelFlag by remember { mutableStateOf<AtomicBoolean?>(null) }
    val scope = rememberCoroutineScope()
    var emptyTrashConfirm by remember { mutableStateOf(false) }
    var permanentDeleteTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var stats by remember(files) { mutableStateOf<Triple<Long, Int, Int>?>(null) }
    var largest by remember(files) { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var possibleDuplicates by remember(files) { mutableStateOf<List<List<DocumentFile>>>(emptyList()) }
    var trashItems by remember(files) { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var analysisBusy by remember(files) { mutableStateOf(true) }
    var restoreBusy by remember { mutableStateOf(false) }
    LaunchedEffect(files) {
        analysisBusy = true
        val result = withContext(Dispatchers.IO) {
            Triple(scanStorage(files), findLargestFiles(files, 10), Pair(findPossibleDuplicates(context, files), findTrashItems(files)))
        }
        stats = result.first
        largest = result.second
        possibleDuplicates = result.third.first
        trashItems = result.third.second
        analysisBusy = false
    }
    Column(modifier.fillMaxSize().padding(18.dp)) {
        Text("Storage tools", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(16.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("Selected folder analysis", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stats?.let { humanSize(it.first) } ?: if (analysisBusy) "Scanning…" else "—", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text(stats?.let { "${it.second} files · ${it.third} folders" } ?: "Storage scan in progress", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text("Accessible subfolders are included.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (analysisBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Largest files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (largest.isEmpty()) Text("No files found in the selected folder.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        else largest.forEach { file -> ListItem(headlineContent = { Text(file.name ?: "Unnamed", maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(humanSize(file.length())) }, leadingContent = { Icon(iconFor(file.name), null, tint = MaterialTheme.colorScheme.primary) }, trailingContent = { IconButton(onClick = { launchDocument(context, file, false) }) { Icon(Icons.Default.OpenInNew, "Open file") } }) }
        Spacer(Modifier.height(14.dp))
        Text("Possible duplicates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Verified with SHA-256 after matching file name and size; review before deleting.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (possibleDuplicates.isEmpty()) Text("No possible duplicates found.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        else possibleDuplicates.take(20).forEach { group ->
            ListItem(headlineContent = { Text(group.first().name ?: "Unnamed", maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text("${group.size} identical copies · ${humanSize(group.first().length())} each\n" + group.take(3).joinToString(" · ") { it.parentFile?.name ?: "Storage" }, maxLines = 2, overflow = TextOverflow.Ellipsis) }, leadingContent = { Icon(Icons.Default.ContentCopy, null, tint = MaterialTheme.colorScheme.primary) })
        }
        Spacer(Modifier.height(14.dp))
        Text("Trash", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Items moved here can be restored to their original folder.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (trashItems.isNotEmpty()) OutlinedButton(onClick = { emptyTrashConfirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Empty Trash permanently") }
        if (trashItems.isEmpty()) Text("Trash is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        else trashItems.take(50).forEach { item ->
            ListItem(headlineContent = { Text(trashOriginalName(item.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(if (item.isDirectory) "Folder" else humanSize(item.length())) },
                trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !restoreBusy && !busy, onClick = {
                        restoreBusy = true
                        scope.launch {
                            val restored = withContext(Dispatchers.IO) { restoreFromTrash(item) }
                            restoreBusy = false
                            if (restored) onChanged()
                            message = if (restored) "Restored successfully" else "Could not restore; original name may already exist or folder access was lost"
                        }
                    }) { Text(if (restoreBusy) "Working…" else "Restore") }
                    TextButton(enabled = !busy && !restoreBusy, onClick = { permanentDeleteTarget = item }) { Text("Delete", color = Color(0xFFB3261E)) }
                } })
        }
        Spacer(Modifier.height(14.dp))
        Text("ZIP tools", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Button(enabled = folder != null && !busy, onClick = {
            busy = true
            scope.launch {
                val flag = AtomicBoolean(false); cancelFlag = flag
                val result = withContext(Dispatchers.IO) { runCatching { zipFolder(context, folder!!, flag) } }
                cancelFlag = null
                message = result.fold({ "Created ${it.name}" }, { "ZIP failed: ${it.message}" })
                busy = false
                onChanged()
            }
        }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.FolderZip, null); Spacer(Modifier.width(8.dp)); Text("Create ZIP of current folder") }
        files.filter { file ->
            file.isFile && file.name?.substringAfterLast('.', "")?.lowercase() in setOf("zip", "rar", "7z")
        }.forEach { archive ->
            val extension = archive.name?.substringAfterLast('.', "")?.lowercase()
            OutlinedButton(enabled = !busy && folder != null, onClick = {
                busy = true
                scope.launch {
                    val flag = AtomicBoolean(false); cancelFlag = flag
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            when (extension) {
                                "zip" -> unzipInto(context, archive, folder!!, flag)
                                "rar" -> unrarInto(context, archive, folder!!, flag)
                                "7z" -> un7zInto(context, archive, folder!!, flag)
                                else -> error("Unsupported archive")
                            }
                        }
                    }
                    cancelFlag = null
                    message = result.fold({ "Extracted $it entries" }, { "Extraction failed: ${it.message}" })
                    busy = false
                    onChanged()
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Unarchive, null); Spacer(Modifier.width(8.dp)); Text("Extract ${archive.name}")
            }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Working… please keep the app open.", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { cancelFlag?.set(true) }) { Text("Cancel") }
            }
        }
        Text("Create ZIP and extract ZIP, RAR v7, and 7z archives. Password-protected archives are not supported in this version.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    if (emptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { emptyTrashConfirm = false },
            title = { Text("Empty Trash?") },
            text = { Text("All items in Trash will be permanently deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    emptyTrashConfirm = false
                    busy = true
                    scope.launch {
                        val failed = withContext(Dispatchers.IO) { trashItems.count { item -> !deleteTree(item) } }
                        busy = false
                        onChanged()
                        message = if (failed == 0) "Trash emptied" else "$failed item(s) could not be deleted"
                    }
                }) { Text("Empty Trash", color = Color(0xFFB3261E)) }
            },
            dismissButton = { TextButton(onClick = { emptyTrashConfirm = false }) { Text("Cancel") } }
        )
    }
    permanentDeleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { permanentDeleteTarget = null },
            title = { Text("Delete permanently?") },
            text = { Text("This item cannot be restored after deletion.") },
            confirmButton = {
                TextButton(onClick = {
                    permanentDeleteTarget = null
                    busy = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { deleteTree(item) }
                        busy = false
                        onChanged()
                        message = if (ok) "Permanently deleted" else "Could not delete item"
                    }
                }) { Text("Delete", color = Color(0xFFB3261E)) }
            },
            dismissButton = { TextButton(onClick = { permanentDeleteTarget = null }) { Text("Cancel") } }
        )
    }
    message?.let { AlertDialog(onDismissRequest = { message = null }, title = { Text("Storage tools") }, text = { Text(it) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }) }
}

private fun findPossibleDuplicates(context: android.content.Context, items: List<DocumentFile>): List<List<DocumentFile>> {
    val all = mutableListOf<DocumentFile>()
    val pending = ArrayDeque<DocumentFile>()
    items.forEach { pending.add(it) }
    var visited = 0
    while (pending.isNotEmpty() && visited < 10000) {
        val item = pending.removeLast(); visited++
        if (item.name.orEmpty().startsWith(".supto_trash_")) continue
        if (item.isDirectory) runCatching { item.listFiles().forEach { pending.add(it) } } else all.add(item)
    }
    return all.filter { it.length() > 0L }
        .groupBy { (it.name.orEmpty().lowercase()) to it.length() }
        .values.filter { it.size > 1 }
        .take(100)
        .mapNotNull { candidates ->
            val verified = candidates.groupBy { file ->
                runCatching {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    context.contentResolver.openInputStream(file.uri)?.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            digest.update(buffer, 0, read)
                        }
                    } ?: error("Cannot read file")
                    digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                }.getOrNull()
            }
            verified.filterKeys { it != null }.values.filter { it.size > 1 }.flatten().takeIf { it.size > 1 }
        }
}
private fun findLargestFiles(items: List<DocumentFile>, limit: Int): List<DocumentFile> {
    val result = mutableListOf<DocumentFile>()
    val pending = ArrayDeque<DocumentFile>()
    items.forEach { pending.add(it) }
    var visited = 0
    while (pending.isNotEmpty() && visited < 10000) {
        val item = pending.removeLast(); visited++
        if (item.name.orEmpty().startsWith(".supto_trash_")) continue
        if (item.isDirectory) runCatching { item.listFiles().forEach { pending.add(it) } } else result.add(item)
    }
    return result.sortedByDescending { it.length() }.take(limit)
}
private fun scanStorage(items: List<DocumentFile>): Triple<Long, Int, Int> {
    var bytes = 0L; var count = 0; var dirs = 0
    val pending = ArrayDeque<DocumentFile>(); items.forEach { pending.add(it) }
    var visited = 0
    while (pending.isNotEmpty() && visited < 10000) {
        val item = pending.removeLast(); visited++
        if (item.name.orEmpty().startsWith(".supto_trash_")) continue
        if (item.isDirectory) { dirs++; runCatching { item.listFiles().forEach { pending.add(it) } } }
        else { count++; bytes += item.length().coerceAtLeast(0L) }
    }
    return Triple(bytes, count, dirs)
}

private fun zipFolder(context: android.content.Context, folder: DocumentFile, cancelled: AtomicBoolean): DocumentFile {
    val filename = (folder.name ?: "Folder").replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "Folder" } + ".zip"
    require(findChildIgnoreCase(folder, filename) == null) { "An archive named $filename already exists" }
    val output = folder.createFile("application/zip", filename) ?: error("Cannot create ZIP here")
    try {
        context.contentResolver.openOutputStream(output.uri)?.use { stream ->
            ZipOutputStream(stream).use { zip ->
                val pending = ArrayDeque<Pair<DocumentFile, String>>()
                folder.listFiles().filter { it.uri != output.uri && !it.name.orEmpty().startsWith(".supto_trash_") }.forEach { file ->
                    val name = file.name ?: error("Unnamed item in folder")
                    require(isSafeItemName(name)) { "Unsafe item name: $name" }
                    pending.add(file to name)
                }
                val seenEntries = mutableSetOf<String>()
                var n = 0
                while (pending.isNotEmpty() && n++ < 10000) {
                    check(!cancelled.get()) { "Operation cancelled" }
                    val (file, path) = pending.removeLast()
                    val entryPath = if (file.isDirectory) path.trimEnd('/') + "/" else path
                    val entryKey = entryPath.trimEnd('/').lowercase(java.util.Locale.ROOT)
                    require(seenEntries.add(entryKey)) { "Duplicate archive path: $entryPath" }
                    if (file.isDirectory) {
                        zip.putNextEntry(ZipEntry(entryPath)); zip.closeEntry()
                        file.listFiles().filter { !it.name.orEmpty().startsWith(".supto_trash_") }.forEach { child ->
                            val childName = child.name ?: error("Unnamed item in folder")
                            require(isSafeItemName(childName)) { "Unsafe item name: $childName" }
                            pending.add(child to "$path/$childName")
                        }
                    } else {
                        zip.putNextEntry(ZipEntry(entryPath))
                        context.contentResolver.openInputStream(file.uri)?.use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                check(!cancelled.get()) { "Operation cancelled" }
                                val read = input.read(buffer)
                                if (read < 0) break
                                zip.write(buffer, 0, read)
                            }
                        } ?: error("Cannot read ${file.name}")
                        zip.closeEntry()
                    }
                }
                check(pending.isEmpty()) { "Too many files to archive" }
            }
        } ?: error("Cannot open ZIP output")
        return output
    } catch (e: Exception) { output.delete(); throw e }
}

private fun unzipInto(context: android.content.Context, archive: DocumentFile, destination: DocumentFile, cancelled: AtomicBoolean): Int {
    var count = 0
    var totalBytes = 0L
    val created = mutableListOf<DocumentFile>()
    try {
        context.contentResolver.openInputStream(archive.uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    check(!cancelled.get()) { "Operation cancelled" }
                    val entry = zip.nextEntry ?: break
                    val parts = safeZipEntrySegments(entry.name)
                    if (parts.isNotEmpty()) {
                        var parent = destination
                        parts.dropLast(1).forEach { part ->
                            val existing = findChildIgnoreCase(parent, part)
                            require(existing == null || existing.isDirectory) { "A file blocks folder $part" }
                            parent = existing ?: (parent.createDirectory(part) ?: error("Cannot create folder $part")).also { created.add(it) }
                        }
                        val name = parts.last()
                        if (entry.isDirectory) {
                            val existing = findChildIgnoreCase(parent, name)
                            require(existing == null || existing.isDirectory) { "A file named $name already exists" }
                            if (existing == null) created.add(parent.createDirectory(name) ?: error("Cannot create folder $name"))
                        } else {
                            require(findChildIgnoreCase(parent, name) == null) { "An item named $name already exists" }
                            val target = parent.createFile("application/octet-stream", name) ?: error("Cannot create file $name")
                            created.add(target)
                            context.contentResolver.openOutputStream(target.uri)?.use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    check(!cancelled.get()) { "Operation cancelled" }
                                    val read = zip.read(buffer)
                                    if (read < 0) break
                                    totalBytes += read
                                    require(totalBytes <= 1024L * 1024L * 1024L) { "ZIP expands beyond 1 GiB safety limit" }
                                    output.write(buffer, 0, read)
                                }
                            } ?: error("Cannot write file $name")
                        }
                        count++
                        require(count <= 10000) { "ZIP has too many entries" }
                    }
                    zip.closeEntry()
                }
            }
        } ?: error("Cannot read archive")
        return count
    } catch (e: Exception) {
        created.asReversed().forEach { runCatching { it.delete() } }
        throw e
    }
}
private fun copyDocument(context: android.content.Context, source: DocumentFile, destination: DocumentFile, cancelled: AtomicBoolean): DocumentFile {
    check(!cancelled.get()) { "Operation cancelled" }
    val name = source.name ?: error("Unnamed item")
    require(findChildIgnoreCase(destination, name) == null) { "An item named $name already exists" }
    if (source.isDirectory) {
        val created = destination.createDirectory(name) ?: error("Cannot create folder $name")
        try {
            source.listFiles().filterNot { it.name.orEmpty().startsWith(".supto_trash_") }.forEach { copyDocument(context, it, created, cancelled) }
            return created
        } catch (e: Exception) {
            deleteTree(created)
            throw e
        }
    }
    val target = destination.createFile(source.type ?: "application/octet-stream", name) ?: error("Cannot create $name")
    try {
        context.contentResolver.openInputStream(source.uri)?.use { input ->
            context.contentResolver.openOutputStream(target.uri)?.use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    check(!cancelled.get()) { "Operation cancelled" }
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
            } ?: error("Cannot write $name")
        } ?: error("Cannot read $name")
        return target
    } catch (e: Exception) { target.delete(); throw e }
}

private fun isDescendant(candidate: DocumentFile, ancestor: DocumentFile): Boolean {
    var node: DocumentFile? = candidate
    while (node != null) {
        if (node.uri == ancestor.uri) return true
        node = node.parentFile
    }
    return false
}


internal fun findChildIgnoreCase(parent: DocumentFile, name: String): DocumentFile? =
    parent.listFiles().firstOrNull { it.name.equals(name, ignoreCase = true) }

private fun moveToTrash(item: DocumentFile): Boolean = runCatching {
    val original = item.name ?: return false
    if (original.startsWith(".supto_trash_")) return false
    val parent = item.parentFile ?: return false
    val stamp = System.currentTimeMillis()
    var suffix = 0
    var candidate = ".supto_trash_${stamp}__$original"
    while (findChildIgnoreCase(parent, candidate) != null && suffix < 10000) {
        suffix++
        candidate = ".supto_trash_${stamp}_${suffix}__$original"
    }
    findChildIgnoreCase(parent, candidate) == null && item.renameTo(candidate)
}.getOrDefault(false)

private fun findTrashItems(items: List<DocumentFile>): List<DocumentFile> {
    val found = mutableListOf<DocumentFile>()
    val pending = ArrayDeque<DocumentFile>()
    items.forEach { pending.add(it) }
    var visited = 0
    while (pending.isNotEmpty() && visited < 10000) {
        val item = pending.removeLast(); visited++
        if (item.name?.startsWith(".supto_trash_") == true) found.add(item)
        else if (item.isDirectory) runCatching { item.listFiles().forEach { pending.add(it) } }
    }
    return found
}

private fun trashOriginalName(name: String?): String = parseTrashOriginalName(name) ?: "Trashed item"

private fun restoreFromTrash(item: DocumentFile): Boolean = runCatching {
    val parent = item.parentFile ?: return false
    val name = parseTrashOriginalName(item.name) ?: return false
    var targetName = name
    if (parent.findFile(targetName) != null) {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var suffix = 1
        do {
            targetName = "$base (restored $suffix)$ext"
            suffix++
        } while (parent.findFile(targetName) != null && suffix < 10000)
        if (parent.findFile(targetName) != null) return false
    }
    item.renameTo(targetName)
}.getOrDefault(false)

private fun deleteTree(item: DocumentFile): Boolean = runCatching {
    if (item.isDirectory) {
        val children = item.listFiles()
        for (child in children) if (!deleteTree(child)) return false
    }
    item.delete()
}.getOrDefault(false)

private fun iconFor(name: String?): androidx.compose.ui.graphics.vector.ImageVector = when (name?.substringAfterLast('.', "")?.lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp", "heic" -> Icons.Default.Image
    "mp4", "mkv", "mov", "webm" -> Icons.Default.VideoFile
    "mp3", "wav", "m4a", "ogg" -> Icons.Default.AudioFile
    "pdf", "doc", "docx", "txt", "xls", "xlsx", "ppt", "pptx" -> Icons.Default.Description
    "zip", "rar", "7z", "tar", "gz" -> Icons.Default.FolderZip
    else -> Icons.Default.InsertDriveFile
}
private fun formatModified(seconds: Long): String = if (seconds <= 0L) "Date unavailable" else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(seconds * 1000L))

private fun humanSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
    n < 1024L * 1024L * 1024L -> "%.1f MB".format(n / (1024.0 * 1024.0))
    else -> "%.2f GB".format(n / (1024.0 * 1024.0 * 1024.0))
}
