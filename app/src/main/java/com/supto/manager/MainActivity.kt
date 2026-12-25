package com.supto.manager

import android.net.Uri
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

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
    var treeUri by remember { mutableStateOf<Uri?>(null) }
    var current by remember { mutableStateOf<DocumentFile?>(null) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var grid by remember { mutableStateOf(true) }
    var tab by remember { mutableStateOf("Home") }
    var refresh by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var mediaItems by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var permissionDenied by remember { mutableStateOf(false) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionDenied = result.values.none { it }
        if (result.values.any { it }) mediaItems = loadMedia(context, category)
    }
    val manageAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, 3) }
            treeUri = uri
            current = DocumentFile.fromTreeUri(context, uri)
            tab = "Browse"
            refresh++
        }
    }
    val hasAllFilesAccess = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
    val root = remember(treeUri, refresh, hasAllFilesAccess) { treeUri?.let { DocumentFile.fromTreeUri(context, it) } ?: if (hasAllFilesAccess) DocumentFile.fromFile(Environment.getExternalStorageDirectory()) else null }
    val requestStorageAccess: () -> Unit = { if (Build.VERSION.SDK_INT >= 30 && !hasAllFilesAccess) { val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName)); runCatching { manageAccessLauncher.launch(intent) }.onFailure { manageAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } } else picker.launch(treeUri) }
    val folder = current ?: root
    val files = remember(folder, refresh) {
        folder?.listFiles()?.sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name?.lowercase().orEmpty() }) ?: emptyList()
    }
    val shown = files.filter { it.name.orEmpty().contains(search, ignoreCase = true) }
    LaunchedEffect(category, tab, refresh) {
        if (tab == "Browse" && category != null) {
            val missing = mediaPermissions(category!!).filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) { permissionDenied = false; mediaItems = loadMedia(context, category) }
            else mediaPermissionLauncher.launch(missing.toTypedArray())
        }
    }
    val filteredMedia = mediaItems.filter { it.name.contains(search, true) }

    MaterialTheme(colorScheme = lightColorScheme(primary = Blue, background = Page, surface = Color.White)) {
        Scaffold(
            containerColor = Page,
            topBar = {
                TopAppBar(
                    title = { Column { Text("Supto Manager", color = Navy, fontWeight = FontWeight.Bold); Text("Your files, your control.", color = Color.Gray, style = MaterialTheme.typography.labelSmall) } },
                    actions = {
                        IconButton(onClick = { grid = !grid }) { Icon(if (grid) Icons.Default.ViewList else Icons.Default.GridView, "Change layout") }
                        IconButton(onClick = { picker.launch(treeUri) }) { Icon(Icons.Default.FolderOpen, "Select folder") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Page)
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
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
                "Home" -> HomeScreen(Modifier.padding(padding), root != null, requestStorageAccess, { tab = "Browse"; current = root }, { chosen -> category = chosen; search = ""; tab = "Browse"; current = root; if (chosen in listOf("Documents", "Archives", "Downloads") && Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) requestStorageAccess() })
                "Tools" -> ToolsScreen(Modifier.padding(padding), files)
                else -> Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current != null && current != root) IconButton(onClick = { current = current?.parentFile; search = "" }) { Icon(Icons.Default.ArrowBack, "Back") }
                        Text(category ?: folder?.name ?: "Browse files", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${if (category != null) filteredMedia.size else shown.size} items", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search files and folders") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    Spacer(Modifier.height(12.dp))
                    if (category != null) {
                        when {
                            permissionDenied -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Permission needed", fontWeight = FontWeight.SemiBold)
                                    Text("Allow access to show your files.", color = Color.Gray)
                                    Button(onClick = { mediaPermissionLauncher.launch(mediaPermissions(category!!).toTypedArray()) }) { Text("Grant permission") }
                                }
                            }
                            filteredMedia.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(if (search.isBlank()) "No ${category!!.lowercase()} found" else "No matching files", color = Color.Gray)
                            }
                            grid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(filteredMedia, key = { it.uri.toString() }) { item -> MediaCard(item) { openMedia(context, item) } }
                            }
                            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp)) {
                                items(filteredMedia, key = { it.uri.toString() }) { item -> MediaRow(item) { openMedia(context, item) } }
                            }
                        }
                    } else when {
                        folder == null -> EmptyState(Modifier.weight(1f)) { picker.launch(treeUri) }
                        shown.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text(if (search.isBlank()) "This folder is empty" else "No matching files", color = Color.Gray) }
                        grid -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(shown, key = { it.uri.toString() }) { f -> FileCard(f, { openFile(f) { current = it; search = "" } }, { if (f.delete()) refresh++ else notice = "Could not delete this item" }) }
                        }
                        else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp)) {
                            items(shown, key = { it.uri.toString() }) { f -> FileRow(f, { openFile(f) { current = it; search = "" } }, { if (f.delete()) refresh++ else notice = "Could not delete this item" }) }
                        }
                    }
                }
            }
            if (dialog) AlertDialog(
                onDismissRequest = { dialog = false },
                title = { Text("Create folder") },
                text = { OutlinedTextField(folderName, { folderName = it }, label = { Text("Folder name") }, singleLine = true) },
                confirmButton = { TextButton(onClick = {
                    if (folderName.isNotBlank()) {
                        if (folder?.createDirectory(folderName) != null) refresh++ else notice = "Could not create folder"
                        folderName = ""
                    }
                    dialog = false
                }) { Text("Create") } },
                dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancel") } }
            )
            notice?.let { AlertDialog(onDismissRequest = { notice = null }, title = { Text("Supto Manager") }, text = { Text(it) }, confirmButton = { TextButton(onClick = { notice = null }) { Text("OK") } }) }
        }
    }
}


private data class MediaEntry(val uri: Uri, val name: String, val mime: String, val size: Long)

private fun mediaPermissions(category: String): List<String> {
    if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return emptyList()
    if (Build.VERSION.SDK_INT >= 30 && category in listOf("Documents", "Archives", "Downloads")) return emptyList()
    if (Build.VERSION.SDK_INT >= 33) return when (category) {
        "Images" -> listOf(Manifest.permission.READ_MEDIA_IMAGES)
        "Videos" -> listOf(Manifest.permission.READ_MEDIA_VIDEO)
        "Audio" -> listOf(Manifest.permission.READ_MEDIA_AUDIO)
        else -> listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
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
    val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE)
    val result = mutableListOf<MediaEntry>()
    runCatching {
        val selection = if (category == "Downloads") MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?" else null
        val selectionArgs = if (category == "Downloads") arrayOf("Download/%") else null
        context.contentResolver.query(collection, projection, selection, selectionArgs, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: "Unnamed"
                val ext = name.substringAfterLast('.', "").lowercase()
                val ok = when (category) {
                    "Documents" -> ext in setOf("pdf","doc","docx","txt","rtf","xls","xlsx","ppt","pptx","csv","odt")
                    "Archives" -> ext in setOf("zip","rar","7z","tar","gz")
                    else -> true
                }
                if (ok) result.add(MediaEntry(Uri.withAppendedPath(collection, cursor.getLong(idCol).toString()), name, cursor.getString(mimeCol) ?: "*/*", cursor.getLong(sizeCol)))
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
private fun MediaCard(item: MediaEntry, click: () -> Unit) {
    Card(onClick = click, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Icon(Icons.Default.InsertDriveFile, null, tint = Blue, modifier = Modifier.size(42.dp))
            Spacer(Modifier.height(10.dp))
            Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Navy)
            Text(humanSize(item.size), color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun MediaRow(item: MediaEntry, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { click() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.InsertDriveFile, null, tint = Blue, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(item.name, fontWeight = FontWeight.Medium); Text(humanSize(item.size), color = Color.Gray, style = MaterialTheme.typography.labelSmall) }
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
private fun HomeScreen(modifier: Modifier, connected: Boolean, choose: () -> Unit, browse: () -> Unit, category: (String) -> Unit) {
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(8.dp))
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Navy), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp)) {
                Text("YOUR STORAGE", color = Color(0xFFB8C8F4), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(if (connected) "Storage connected" else "All your files,\none simple place.", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(if (connected) "Browse and organize your selected folder." else "Choose a folder to start managing files securely.", color = Color(0xFFD4DCF1), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(18.dp))
                Button(onClick = if (connected) browse else choose, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Navy)) {
                    Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text(if (connected) "Browse files" else "Grant storage access")
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Text("Explore categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Navy)
        Spacer(Modifier.height(12.dp))
        val categories = listOf("Images" to Icons.Default.Image, "Videos" to Icons.Default.VideoLibrary, "Audio" to Icons.Default.AudioFile, "Documents" to Icons.Default.Description, "Downloads" to Icons.Default.Download, "Archives" to Icons.Default.FolderZip)
        categories.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                pair.forEach { (label, icon) ->
                    Card(onClick = { category(label) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, null, tint = Blue); Spacer(Modifier.width(10.dp)); Text(label, fontWeight = FontWeight.Medium, color = Navy)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, null, tint = Color(0xFF16865B)); Spacer(Modifier.width(12.dp))
                Column { Text("Private by design", fontWeight = FontWeight.SemiBold); Text("Files stay on your device.", color = Color.Gray, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun FileCard(file: DocumentFile, click: () -> Unit, delete: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable { click() }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Box(Modifier.size(44.dp).background(Color(0xFFE9EFFF), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (file.isDirectory) Icons.Default.Folder else iconFor(file.name), null, tint = Blue)
            }
            Spacer(Modifier.height(12.dp))
            Text(file.name ?: "Unnamed", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Navy)
            Text(if (file.isDirectory) "Folder" else humanSize(file.length()), color = Color.Gray, style = MaterialTheme.typography.labelSmall)
            if (!file.isDirectory) TextButton(onClick = delete, contentPadding = PaddingValues(0.dp)) { Text("Delete", color = Color(0xFFB3261E)) }
        }
    }
}

@Composable
private fun FileRow(file: DocumentFile, click: () -> Unit, delete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { click() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (file.isDirectory) Icons.Default.Folder else iconFor(file.name), null, tint = Blue, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name ?: "Unnamed", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (file.isDirectory) "Folder" else humanSize(file.length()), color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
        if (!file.isDirectory) IconButton(onClick = delete) { Icon(Icons.Default.DeleteOutline, "Delete", tint = Color.Gray) }
        else Icon(Icons.Default.ChevronRight, null, tint = Color.Gray)
    }
    HorizontalDivider(color = Color(0xFFE9ECF2))
}

@Composable
private fun EmptyState(modifier: Modifier, choose: () -> Unit) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.FolderOff, null, tint = Color.Gray, modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(12.dp)); Text("No folder selected", fontWeight = FontWeight.SemiBold)
        Text("Grant access to a folder to browse files.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp)); Button(onClick = choose) { Text("Choose folder") }
    }
}

@Composable
private fun ToolsScreen(modifier: Modifier, files: List<DocumentFile>) {
    val bytes = files.filter { it.isFile }.sumOf { it.length() }
    Column(modifier.fillMaxSize().padding(18.dp)) {
        Text("Storage tools", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Navy)
        Spacer(Modifier.height(16.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("Files in current folder", color = Color.Gray)
                Text(humanSize(bytes), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Navy)
                Text("Folders are not recursively counted.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            }
        }
        listOf("Browse folders" to "Explore files in the folder you selected.", "Search" to "Find items by filename.", "Privacy" to "No account, advertising or analytics.").forEach {
            ListItem(headlineContent = { Text(it.first, fontWeight = FontWeight.SemiBold) }, supportingContent = { Text(it.second) }, leadingContent = { Icon(Icons.Default.TipsAndUpdates, null, tint = Blue) })
        }
    }
}

private fun iconFor(name: String?): androidx.compose.ui.graphics.vector.ImageVector = when (name?.substringAfterLast('.', "")?.lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp", "heic" -> Icons.Default.Image
    "mp4", "mkv", "mov", "webm" -> Icons.Default.VideoFile
    "mp3", "wav", "m4a", "ogg" -> Icons.Default.AudioFile
    "pdf", "doc", "docx", "txt", "xls", "xlsx", "ppt", "pptx" -> Icons.Default.Description
    "zip", "rar", "7z", "tar", "gz" -> Icons.Default.FolderZip
    else -> Icons.Default.InsertDriveFile
}
private fun humanSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
    n < 1024L * 1024L * 1024L -> "%.1f MB".format(n / (1024.0 * 1024.0))
    else -> "%.2f GB".format(n / (1024.0 * 1024.0 * 1024.0))
}
