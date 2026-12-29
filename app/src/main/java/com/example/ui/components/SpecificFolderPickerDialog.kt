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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreateNewFolder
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

@Composable
fun SpecificFolderPickerDialog(
    title: String,
    initialPath: String?,
    storageVolumes: List<StorageVolumeInfo>,
    onFolderSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    // Default to internal storage root if initialPath is null or invalid
    val defaultRoot = remember(storageVolumes) {
        val internal = storageVolumes.find { !it.isRemovable }?.path
        internal ?: Environment.getExternalStorageDirectory().absolutePath
    }

    var currentPath by remember {
        val start = initialPath?.takeIf { File(it).exists() && File(it).isDirectory } ?: defaultRoot
        mutableStateOf(start)
    }

    var manualInputMode by remember { mutableStateOf(false) }
    var manualPathText by remember { mutableStateOf(currentPath) }
    var isManualPathValid by remember { mutableStateOf(true) }
    var showHidden by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }

    var isLoadingSubfolders by remember { mutableStateOf(true) }
    var isValidDir by remember { mutableStateOf(true) }
    var isDirReadable by remember { mutableStateOf(true) }
    var usedSaf by remember { mutableStateOf(false) }
    var reloadTrigger by remember { mutableStateOf(0) }
    var parentPath by remember { mutableStateOf<String?>(null) }
    var subfolders by remember { mutableStateOf<List<SubfolderEntry>>(emptyList()) }
    var dirFiles by remember { mutableStateOf<List<FilePreviewEntry>>(emptyList()) }

    // SAF System Folder Launcher
    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val resolved = StorageDetector.uriToPath(context, uri)
            if (resolved != null) {
                SafTreeStore.persistTreeUri(context, uri, resolved)
                currentPath = resolved
                manualPathText = resolved
                searchQuery = ""
                reloadTrigger++
            }
        }
    }

    val currentDir = remember(currentPath) { File(currentPath) }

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
        isValidDir = loaded.first
        parentPath = loaded.second
        subfolders = loaded.third.subfolders
        dirFiles = loaded.third.files
        isDirReadable = loaded.third.isReadable
        usedSaf = loaded.third.usedSaf
        isLoadingSubfolders = false
    }

    LaunchedEffect(manualPathText, manualInputMode) {
        if (!manualInputMode) return@LaunchedEffect
        val valid = withContext(Dispatchers.IO) {
            val trimmed = manualPathText.trim()
            val testF = File(trimmed)
            SafTreeStore.hasSafAccessForPath(context, trimmed) || (testF.exists() && testF.isDirectory)
        }
        isManualPathValid = valid
    }

    val filteredSubfolders = remember(subfolders, searchQuery) {
        if (searchQuery.isBlank()) subfolders
        else subfolders.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    val filteredFiles = remember(dirFiles, searchQuery) {
        if (searchQuery.isBlank()) dirFiles
        else dirFiles.filter { it.name.contains(searchQuery.trim(), ignoreCase = true) }
    }

    // Common shortcuts
    val commonShortcuts = remember(context) { StorageDetector.getCommonDirectories(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .heightIn(max = 680.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Clear, contentDescription = "Tutup")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Storage Root Switcher (Internal vs SD Card)
                if (storageVolumes.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(storageVolumes) { vol ->
                            val isCurrentVol = currentPath.startsWith(vol.path)
                            FilterChip(
                                selected = isCurrentVol,
                                onClick = {
                                    currentPath = vol.path
                                    manualPathText = vol.path
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (vol.isRemovable) Icons.Default.SdCard else Icons.Default.Smartphone,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(if (vol.isRemovable) "Kartu SD" else "Internal", fontSize = 12.sp) }
                            )
                        }
                    }
                }

                // Quick Shortcuts Row
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(commonShortcuts) { (name, path) ->
                        val isSelected = currentPath == path
                        AssistChip(
                            onClick = {
                                if (File(path).exists()) {
                                    currentPath = path
                                    manualPathText = path
                                }
                            },
                            label = { Text(name, fontSize = 11.sp) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        )
                    }
                }

                // Breadcrumb / Current Path Display with UP button
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Up Button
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
                                contentDescription = "Naik Satu Tingkat",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Path text
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentDir.name.ifEmpty { "Root" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentPath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        // Toggle manual edit mode
                        IconButton(onClick = { manualInputMode = !manualInputMode }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit Path Manual",
                                tint = if (manualInputMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Manual Path Input Field (Expandable)
                if (manualInputMode) {
                    OutlinedTextField(
                        value = manualPathText,
                        onValueChange = {
                            manualPathText = it
                            val testF = File(it.trim())
                            if (testF.exists() && testF.isDirectory) {
                                currentPath = testF.absolutePath
                            }
                        },
                        label = { Text("Ketik atau tempel path folder") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_folder_path_input"),
                        singleLine = true,
                        supportingText = {
                            if (isManualPathValid) {
                                Text("✓ Folder valid ditemukan", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                            } else {
                                Text("✗ Folder tidak ditemukan", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                            }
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
                            Icon(imageVector = Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(imageVector = Icons.Default.Clear, contentDescription = "Hapus pencarian")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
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
                        }
                    )
                }

                // Subdirectories + files summary
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isDirReadable) "Isi folder: ${filteredSubfolders.size} subfolder • ${filteredFiles.size} file"
                        else "Isi folder terkunci izin Android",
                        style = MaterialTheme.typography.labelMedium,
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
                                text = "SAF Aktif",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    when {
                        isLoadingSubfolders -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            }
                        }
                        !isDirReadable -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Isi folder ini dibatasi sistem Android (umum pada .folder). Ketuk tombol SAF di bawah untuk memberi akses.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                        filteredSubfolders.isEmpty() && filteredFiles.isEmpty() -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (searchQuery.isNotBlank()) "Tidak ditemukan item \"$searchQuery\"."
                                    else "Folder ini kosong.\nAnda dapat langsung memilih folder ini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.padding(4.dp)) {
                                items(filteredSubfolders, key = { "d_${it.path}" }) { folder ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                currentPath = folder.path
                                                manualPathText = folder.path
                                                searchQuery = ""
                                            }
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (!folder.isReadable) Icons.Default.Lock else Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = if (!folder.isReadable) MaterialTheme.colorScheme.error
                                            else if (folder.isDotFolder) MaterialTheme.colorScheme.tertiary
                                            else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = folder.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (folder.isDotFolder) {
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
                                                text = if (folder.childCount >= 0) "${folder.childCount} item"
                                                else "Terkunci izin • Buka atau pilih via SAF",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (folder.childCount >= 0) MaterialTheme.colorScheme.onSurfaceVariant
                                                else MaterialTheme.colorScheme.error,
                                                fontSize = 10.sp
                                            )
                                        }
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

                // SAF File Picker Button
                OutlinedButton(
                    onClick = { safLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pilih Lewat File Manager Sistem (SAF)", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValidDir) {
                        onFolderSelected(currentPath)
                        onDismiss()
                    }
                },
                enabled = isValidDir,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_choose_folder_button")
            ) {
                Icon(imageVector = Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gunakan Folder Ini")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
