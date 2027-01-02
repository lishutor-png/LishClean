package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DuplicateGroup
import com.example.model.DuplicateItem
import com.example.model.FileCategory
import com.example.ui.ResultsSortOption
import com.example.ui.StorageLocationFilter
import com.example.ui.components.DuplicateMediaThumbnail
import com.example.ui.components.FilePreviewDialog
import com.example.ui.components.SafeDeleteConfirmDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ResultsScreen(
    groups: List<DuplicateGroup>,
    searchQuery: String,
    selectedCategory: FileCategory,
    storageLocationFilter: StorageLocationFilter,
    sortOption: ResultsSortOption,
    previewItem: Pair<DuplicateGroup, DuplicateItem>?,
    onSearchQueryChange: (String) -> Unit,
    onCategoryChange: (FileCategory) -> Unit,
    onStorageLocationFilterChange: (StorageLocationFilter) -> Unit,
    onSortOptionChange: (ResultsSortOption) -> Unit,
    onToggleSelect: (groupKey: String, itemPath: String) -> Unit,
    onSelectSmartKeepOldest: () -> Unit,
    onSelectSmartKeepNewest: () -> Unit,
    onSelectKeepInternalDeleteExternal: () -> Unit,
    onSelectKeepExternalDeleteInternal: () -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onSetPreview: (DuplicateGroup, DuplicateItem) -> Unit,
    onClearPreview: () -> Unit,
    onDeleteSelected: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showActionsMenu by remember { mutableStateOf(false) }
    var showStorageMenu by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val categoryCounts = remember(groups) {
        val map = mutableMapOf<FileCategory, Int>()
        FileCategory.entries.forEach { cat ->
            val matching = if (cat == FileCategory.ALL) groups else groups.filter { it.category == cat }
            map[cat] = matching.sumOf { it.copiesCount }
        }
        map
    }

    val filteredAndSortedGroups = remember(groups, selectedCategory, storageLocationFilter, searchQuery, sortOption) {
        var result = groups

        if (selectedCategory != FileCategory.ALL) {
            result = result.filter { it.category == selectedCategory }
        }

        when (storageLocationFilter) {
            StorageLocationFilter.ALL -> {}
            StorageLocationFilter.INTERNAL -> result = result.filter { g -> g.items.any { !it.isExternalStorage } }
            StorageLocationFilter.EXTERNAL -> result = result.filter { g -> g.items.any { it.isExternalStorage } }
        }

        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            result = result.filter { group ->
                group.items.any { item ->
                    item.name.lowercase().contains(q) ||
                        item.path.lowercase().contains(q) ||
                        item.file.extension.lowercase().contains(q) ||
                        item.folderName.lowercase().contains(q)
                }
            }
        }

        when (sortOption) {
            ResultsSortOption.SIZE_DESC -> result.sortedByDescending { it.fileSize }
            ResultsSortOption.COUNT_DESC -> result.sortedByDescending { it.items.size }
            ResultsSortOption.NAME_ASC -> result.sortedBy { it.items.firstOrNull()?.name?.lowercase() ?: "" }
            ResultsSortOption.DATE_DESC -> result.sortedByDescending { it.items.maxOfOrNull { item -> item.lastModified } ?: 0L }
        }
    }

    val totalSelectedItems = remember(groups) { groups.sumOf { it.selectedCount } }
    val totalSelectedBytes = remember(groups) { groups.sumOf { it.selectedBytes } }
    val totalWastedBytes = remember(groups) { groups.sumOf { it.wastedBytes } }

    Box(modifier = modifier.fillMaxSize()) {
        if (groups.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Belum Ada Duplikat",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Tidak ada file duplikat yang ditemukan. Mulai pindai untuk memeriksa penyimpanan Anda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("back_to_scan_button")
                ) {
                    Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Mulai Pindai")
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // Simplified top control bar: Search + Sort + Smart Select menu
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("search_duplicates_input"),
                        placeholder = {
                            Text(
                                text = "Cari file atau folder...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Cari",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(imageVector = Icons.Default.Close, contentDescription = "Hapus Pencarian")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                    )

                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.Sort,
                                contentDescription = "Urutkan",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            ResultsSortOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.title,
                                            fontWeight = if (sortOption == option) FontWeight.Bold else FontWeight.Normal,
                                            color = if (sortOption == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        onSortOptionChange(option)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showActionsMenu = true },
                            modifier = Modifier.testTag("smart_select_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Pilihan Cerdas",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showActionsMenu,
                            onDismissRequest = { showActionsMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Simpan Tertua (Master)") },
                                leadingIcon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onSelectSmartKeepOldest()
                                    showActionsMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan Terbaru") },
                                leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onSelectSmartKeepNewest()
                                    showActionsMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan di Internal") },
                                leadingIcon = { Icon(Icons.Default.Smartphone, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onSelectKeepInternalDeleteExternal()
                                    showActionsMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Simpan di Eksternal") },
                                leadingIcon = { Icon(Icons.Default.SdCard, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onSelectKeepExternalDeleteInternal()
                                    showActionsMenu = false
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Pilih Semua Duplikat") },
                                leadingIcon = { Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onSelectAll()
                                    showActionsMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Batalkan Semua") },
                                leadingIcon = { Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDeselectAll()
                                    showActionsMenu = false
                                }
                            )
                        }
                    }
                }

                // Single horizontal category filter row
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(FileCategory.entries) { category ->
                        val count = categoryCounts[category] ?: 0
                        if (count > 0 || category == FileCategory.ALL) {
                            val isSelected = selectedCategory == category
                            FilterChip(
                                selected = isSelected,
                                onClick = { onCategoryChange(category) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = getCategoryIcon(category),
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text("${category.shortName} ($count)", fontSize = 12.sp) }
                            )
                        }
                    }
                }

                // Compact summary strip + storage location dropdown
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("results_summary_card"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${filteredAndSortedGroups.size} grup • Hemat ${DuplicateItem.formatFileSize(totalWastedBytes)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Box {
                        FilterChip(
                            selected = storageLocationFilter != StorageLocationFilter.ALL,
                            onClick = { showStorageMenu = true },
                            leadingIcon = {
                                Icon(
                                    imageVector = when (storageLocationFilter) {
                                        StorageLocationFilter.ALL -> Icons.Default.Storage
                                        StorageLocationFilter.INTERNAL -> Icons.Default.Smartphone
                                        StorageLocationFilter.EXTERNAL -> Icons.Default.SdCard
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = when (storageLocationFilter) {
                                        StorageLocationFilter.ALL -> "Semua Lokasi"
                                        StorageLocationFilter.INTERNAL -> "Internal"
                                        StorageLocationFilter.EXTERNAL -> "SD / USB"
                                    },
                                    fontSize = 11.sp
                                )
                            }
                        )
                        DropdownMenu(
                            expanded = showStorageMenu,
                            onDismissRequest = { showStorageMenu = false }
                        ) {
                            StorageLocationFilter.entries.forEach { loc ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = loc.title,
                                            fontWeight = if (storageLocationFilter == loc) FontWeight.Bold else FontWeight.Normal,
                                            color = if (storageLocationFilter == loc) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        onStorageLocationFilterChange(loc)
                                        showStorageMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (filteredAndSortedGroups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Tidak ada duplikat yang cocok",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ubah kata kunci atau filter kategori.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredAndSortedGroups, key = { it.groupKey }) { group ->
                            DuplicateGroupCard(
                                group = group,
                                onToggleSelect = { path -> onToggleSelect(group.groupKey, path) },
                                onPreview = { item -> onSetPreview(group, item) }
                            )
                        }
                    }
                }
            }

            // Sticky bottom delete bar
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .testTag("sticky_bottom_action_bar"),
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "$totalSelectedItems terpilih",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hemat ${DuplicateItem.formatFileSize(totalSelectedBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (totalSelectedItems > 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = { showDeleteConfirmDialog = true },
                        enabled = totalSelectedItems > 0,
                        modifier = Modifier.testTag("clean_selected_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(imageVector = Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Hapus")
                    }
                }
            }
        }

        previewItem?.let { (group, item) ->
            FilePreviewDialog(
                group = group,
                item = item,
                onDismiss = onClearPreview,
                onToggleSelect = { onToggleSelect(group.groupKey, item.path) }
            )
        }

        if (showDeleteConfirmDialog) {
            SafeDeleteConfirmDialog(
                selectedCount = totalSelectedItems,
                selectedBytes = totalSelectedBytes,
                onDismiss = { showDeleteConfirmDialog = false },
                onConfirmDelete = { onDeleteSelected() }
            )
        }
    }
}

@Composable
fun DuplicateGroupCard(
    group: DuplicateGroup,
    onToggleSelect: (String) -> Unit,
    onPreview: (DuplicateItem) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd MMM yy", Locale("id", "ID")) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_card_${group.groupKey}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder()
    ) {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${group.items.size} salinan • ${group.items.firstOrNull()?.formattedSize ?: ""}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Terbuang ${group.formattedWastedBytes}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            group.items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (item.isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .clickable { onToggleSelect(item.path) }
                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // On-demand thumbnail (images AND videos — only rendered for duplicate candidates!)
                    DuplicateMediaThumbnail(
                        item = item,
                        size = 56.dp,
                        targetWidthPx = 240,
                        modifier = Modifier.clickable { onPreview(item) }
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (item.isOriginal) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "Master",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp
                                    )
                                }
                            }
                            if (item.isExternalStorage) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = "SD",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp
                                    )
                                }
                            }
                            Text(
                                text = "${item.folderName} • ${dateFormat.format(Date(item.lastModified))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = { onPreview(item) },
                        modifier = Modifier.testTag("preview_button_${item.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = "Pratinjau ${item.name}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Checkbox(
                        checked = item.isSelected,
                        onCheckedChange = { onToggleSelect(item.path) },
                        modifier = Modifier.testTag("checkbox_${item.name}")
                    )
                }

                if (index < group.items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 78.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}
