package com.example.ui.components

import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.model.DuplicateItem
import com.example.model.StorageVolumeInfo
import com.example.scanner.SafTreeStore
import com.example.scanner.StorageDetector
import com.example.scanner.StorageDetector.FilePreviewEntry
import com.example.scanner.StorageDetector.SubfolderEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun canonicalizePath(path: String): String {
    return try {
        File(path).canonicalPath
    } catch (_: Exception) {
        File(path).absolutePath
    }
}

@Composable
fun MultiFolderPickerDialog(
    initialSelectedPaths: List<String>,
    storageVolumes: List<StorageVolumeInfo>,
    includeHiddenDefault: Boolean = true,
    onConfirmSelection: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val defaultRoot = remember(storageVolumes) {
        storageVolumes.find { !it.isRemovable }?.path
            ?: Environment.getExternalStorageDirectory()?.absolutePath
            ?: context.filesDir.absolutePath
    }

    val selectedPaths = remember {
        mutableStateListOf<String>().apply {
            addAll(initialSelectedPaths.distinctBy { canonicalizePath(it) })
        }
    }

    var currentPath by remember {
        val start = initialSelectedPaths.firstOrNull()
            ?.takeIf { File(it).exists() && File(it).isDirectory }
            ?: defaultRoot
        mutableStateOf(start)
    }

    var showHidden by remember { mutableStateOf(includeHiddenDefault) }
    var searchQuery by remember { mutableStateOf("") }
    var manualInputMode by remember { mutableStateOf(false) }
    var manualPathText by remember { mutableStateOf(currentPath) }
    var isManualPathValid by remember { mutableStateOf(true) }

    var isLoadingSubfolders by remember { mutableStateOf(true) }
    var subfolders by remember { mutableStateOf<List<SubfolderEntry>>(emptyList()) }
    var dirFiles by remember { mutableStateOf<List<FilePreviewEntry>>(emptyList()) }
    var isDirReadable by remember { mutableStateOf(true) }
    var usedSaf by remember { mutableStateOf(false) }
    var reloadTrigger by remember { mutableStateOf(0) }
    var isCurrentDirValid by remember { mutableStateOf(true) }
    var parentPath by remember { mutableStateOf<String?>(null) }

    // Load directory listing off the UI thread (with NIO + SAF fallback for .folder)
    LaunchedEffect(currentPath, showHidden, reloadTrigger) {
        isLoadingSubfolders = true
        val loaded = withContext(Dispatchers.IO) {
            val dir = File(currentPath)
            val hasSaf = SafTreeStore.hasSafAccessForPath(context, currentPath)
            val valid = hasSaf || (dir.exists() && dir.isDirectory)
            val parent = dir.parentFile?.takeIf { it.exists() && it.absolutePath != "/" }?.absolutePath
            val contents = if (valid) {
                StorageDetector.readDirectoryContents(context, dir, showHidden)
            } else {
                StorageDetector.DirectoryContentsResult(emptyList(), emptyList(), isReadable = false, usedSaf = false, totalFileCount = 0, totalFileSize = 0L)
            }
            Triple(valid, parent, contents)
        }
        isCurrentDirValid = loaded.first
        parentPath = loaded.second
        subfolders = loaded.third.subfolders
        dirFiles = loaded.third.files
        isDirReadable = loaded.third.isReadable
        usedSaf = loaded.third.usedSaf
        isLoadingSubfolders = false
    }

    // Validate manual input off the UI thread
    LaunchedEffect(manualPathText, manualInputMode) {
        if (!manualInputMode) return@LaunchedEffect
        val valid = withContext(Dispatchers.IO) {
            val trimmed = manualPathText.trim()
            val f = File(trimmed)
            SafTreeStore.hasSafAccessForPath(context, trimmed) || (f.exists() && f.isDirectory)
        }
        isManualPathValid = valid
    }

    val commonShortcuts = remember(context) {
        StorageDetector.getCommonDirectories(context)
    }

    val filteredSubfolders = remember(subfolders, searchQuery) {
        if (searchQuery.isBlank()) subfolders
        else subfolders.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    val filteredFiles = remember(dirFiles, searchQuery) {
        if (searchQuery.isBlank()) dirFiles
        else dirFiles.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val resolved = StorageDetector.uriToPath(context, uri)
            if (resolved != null) {
                SafTreeStore.persistTreeUri(context, uri, resolved)
                val key = canonicalizePath(resolved)
                if (selectedPaths.none { canonicalizePath(it) == key }) {
                    selectedPaths.add(resolved)
                }
                currentPath = resolved
                manualPathText = resolved
                searchQuery = ""
                reloadTrigger++
            }
        }
    }

    fun toggleSelected(path: String) {
        val key = canonicalizePath(path)
        val existingIndex = selectedPaths.indexOfFirst { canonicalizePath(it) == key }
        if (existingIndex >= 0) {
            selectedPaths.removeAt(existingIndex)
        } else {
            selectedPaths.add(path)
        }
    }

    fun isPathSelected(path: String): Boolean {
        val key = canonicalizePath(path)
        return selectedPaths.any { canonicalizePath(it) == key }
    }

    val isCurrentSelected = isPathSelected(currentPath)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .heightIn(max = 760.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Pilih Folder & Subfolder",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Centang beberapa folder atau ketuk untuk buka subfolder",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Tutup")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Storage root switcher
                if (storageVolumes.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(storageVolumes, key = { it.id }) { vol ->
                            val isCurrentVol = currentPath.startsWith(vol.path)
                            FilterChip(
                                selected = isCurrentVol,
                                onClick = {
                                    currentPath = vol.path
                                    manualPathText = vol.path
                                    searchQuery = ""
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (vol.isRemovable) Icons.Default.SdCard else Icons.Default.Smartphone,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (vol.isRemovable) "Kartu SD" else "Internal",
                                        fontSize = 12.sp
                                    )
                                }
                            )
                        }
                    }
                }

                // Quick shortcuts
                if (commonShortcuts.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(commonShortcuts, key = { it.second }) { (label, path) ->
                            AssistChip(
                                onClick = {
                                    currentPath = path
                                    manualPathText = path
                                    searchQuery = ""
                                },
                                label = { Text(label, fontSize = 11.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Folder,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                // Breadcrumb + UP + Edit path
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                parentPath?.let { p ->
                                    currentPath = p
                                    manualPathText = p
                                    searchQuery = ""
                                }
                            },
                            enabled = parentPath != null
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Naik ke folder induk"
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = File(currentPath).name.ifEmpty { currentPath },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { manualInputMode = !manualInputMode }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Ketik path folder manual",
                                tint = if (manualInputMode) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Current folder quick toggle button
                OutlinedButton(
                    onClick = { toggleSelected(currentPath) },
                    enabled = isCurrentDirValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("toggle_current_folder_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = if (isCurrentSelected) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isCurrentSelected) "Hapus Folder Ini dari Pilihan"
                        else "Pilih Folder Saat Ini (${File(currentPath).name.ifEmpty { "Root" }})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp
                    )
                }

                // Optional manual path field
                if (manualInputMode) {
                    OutlinedTextField(
                        value = manualPathText,
                        onValueChange = {
                            manualPathText = it
                        },
                        label = { Text("Ketik atau tempel path folder") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("multi_manual_path_input"),
                        trailingIcon = {
                            if (isManualPathValid) {
                                IconButton(
                                    onClick = {
                                        val clean = manualPathText.trim()
                                        currentPath = clean
                                        if (!isPathSelected(clean)) selectedPaths.add(clean)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Tambahkan path ini",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        },
                        supportingText = {
                            Text(
                                text = if (isManualPathValid) "Folder valid — ketuk + untuk memilih"
                                else "Folder tidak ditemukan",
                                color = if (isManualPathValid) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error,
                                fontSize = 11.sp
                            )
                        }
                    )
                }

                // Search & Dot-folder toggle row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Cari subfolder...", fontSize = 12.sp) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Hapus pencarian"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("search_subfolder_input"),
                        shape = RoundedCornerShape(10.dp)
                    )

                    FilterChip(
                        selected = showHidden,
                        onClick = { showHidden = !showHidden },
                        label = { Text(".folder", fontSize = 11.sp) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Tampilkan folder berawalan titik",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("toggle_dot_folders_chip")
                    )
                }

                // Contents summary header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isDirReadable) "Isi folder: ${filteredSubfolders.size} subfolder • ${filteredFiles.size} file"
                        else "Isi folder terkunci izin Android",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDirReadable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                    if (usedSaf) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Akses SAF Aktif",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Subfolders + files preview list
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    when {
                        isLoadingSubfolders -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(190.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            }
                        }
                        !isDirReadable -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Isi folder ini dibatasi sistem Android (umum terjadi pada .folder tanpa izin penuh). Ketuk tombol SAF di bawah lalu pilih folder ini untuk membuka isinya.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        filteredSubfolders.isEmpty() && filteredFiles.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (searchQuery.isNotBlank()) "Tidak ditemukan item \"$searchQuery\"."
                                    else "Folder ini kosong.\nAnda tetap dapat memilih folder ini dengan tombol di atas.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.padding(4.dp)) {
                                items(filteredSubfolders, key = { "d_${it.path}" }) { entry ->
                                    val checked = isPathSelected(entry.path)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                currentPath = entry.path
                                                manualPathText = entry.path
                                                searchQuery = ""
                                            }
                                            .padding(end = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { toggleSelected(entry.path) }
                                        )
                                        Icon(
                                            imageVector = if (!entry.isReadable) Icons.Default.Lock
                                            else if (checked) Icons.Default.FolderOpen
                                            else Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = if (!entry.isReadable) MaterialTheme.colorScheme.error
                                            else if (entry.isDotFolder) MaterialTheme.colorScheme.tertiary
                                            else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = entry.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (entry.isDotFolder) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    ) {
                                                        Text(
                                                            text = ".dot",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontSize = 9.sp,
                                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = if (entry.childCount >= 0) "${entry.childCount} item • Ketuk untuk buka"
                                                else "Terkunci izin • Buka atau pilih via SAF",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (entry.childCount >= 0) MaterialTheme.colorScheme.onSurfaceVariant
                                                else MaterialTheme.colorScheme.error,
                                                fontSize = 10.sp
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Buka subfolder ${entry.name}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                }

                                if (filteredFiles.isNotEmpty()) {
                                    items(filteredFiles.take(40), key = { "f_${it.path}" }) { fileEntry ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Description,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = fileEntry.name,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = DuplicateItem.formatFileSize(fileEntry.sizeBytes) + if (fileEntry.isDotFile) " • Tersembunyi" else "",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Selected summary strip
                if (selectedPaths.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Terpilih (${selectedPaths.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = { selectedPaths.clear() }) {
                            Text("Hapus Semua", fontSize = 11.sp)
                        }
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(selectedPaths.toList(), key = { it }) { path ->
                            InputChip(
                                selected = true,
                                onClick = { toggleSelected(path) },
                                label = {
                                    Text(
                                        text = File(path).name.ifEmpty { path },
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Hapus ${File(path).name}",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                // SAF picker fallback
                OutlinedButton(
                    onClick = { safLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tambah via File Manager Sistem (SAF)", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmSelection(selectedPaths.toList())
                    onDismiss()
                },
                enabled = selectedPaths.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_multi_folders_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gunakan (${selectedPaths.size} Folder)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
