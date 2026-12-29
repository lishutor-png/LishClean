package com.example.scanner

import android.content.Context
import android.net.Uri
import com.example.model.DuplicateGroup
import com.example.model.DuplicateItem
import com.example.model.FileCategory
import com.example.model.ScanMode
import com.example.model.ScanPerformanceStats
import com.example.model.ScanStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

object DuplicateScannerEngine {

    private val skippedDevFolders = setOf(".git", ".gradle", ".idea", "node_modules")

    private data class ScannedEntry(
        val file: File,
        val path: String,
        val name: String,
        val sizeBytes: Long,
        val lastModified: Long,
        val contentUriString: String? = null
    ) {
        val extension: String
            get() = name.substringAfterLast('.', "").takeIf { name.contains('.') && it != name } ?: ""
    }

    fun scanFolders(
        targetFolders: List<String>,
        scanMode: ScanMode = ScanMode.HASH_SHA256,
        includeHiddenFiles: Boolean = true,
        categoryFilter: FileCategory = FileCategory.ALL,
        minFileSizeBytes: Long = 1L,
        externalStoragePaths: List<String> = emptyList(),
        recursive: Boolean = true,
        context: Context? = null
    ): Flow<ScanProgressEvent> = flow {
        val startTime = System.currentTimeMillis()
        try {
            emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles("Menyiapkan pemindaian...", 0)))

            val allCandidateFiles = mutableListOf<ScannedEntry>()
            val seenCanonicalPaths = HashSet<String>()
            val unreadableFolders = LinkedHashSet<String>()
            var scannedDirsCount = 0

            // 1. File discovery (recursive or direct-only based on user choice)
            val uniqueTargets = targetFolders
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { canonicalKey(File(it)) }

            for (targetPath in uniqueTargets) {
                if (!coroutineContext.isActive) break
                val root = File(targetPath)
                val hasSaf = context != null && SafTreeStore.hasSafAccessForPath(context, targetPath)
                if (!hasSaf && (!root.exists() || !root.isDirectory)) {
                    unreadableFolders.add(targetPath)
                    continue
                }

                if (recursive) {
                    discoverFilesRecursively(
                        dir = root,
                        context = context,
                        includeHidden = includeHiddenFiles,
                        minSizeBytes = minFileSizeBytes,
                        categoryFilter = categoryFilter,
                        onProgress = { currentDir, count ->
                            scannedDirsCount++
                            if (scannedDirsCount % 10 == 0) {
                                emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles(currentDir, count)))
                            }
                        },
                        accumulator = allCandidateFiles,
                        seenCanonicalPaths = seenCanonicalPaths,
                        unreadableFolders = unreadableFolders
                    )
                } else {
                    emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles(root.name.ifEmpty { root.absolutePath }, allCandidateFiles.size)))
                    discoverDirectFiles(
                        dir = root,
                        context = context,
                        includeHidden = includeHiddenFiles,
                        minSizeBytes = minFileSizeBytes,
                        categoryFilter = categoryFilter,
                        accumulator = allCandidateFiles,
                        seenCanonicalPaths = seenCanonicalPaths,
                        unreadableFolders = unreadableFolders
                    )
                }
            }

            val totalDiscovered = allCandidateFiles.size
            if (totalDiscovered < 2) {
                val stats = ScanPerformanceStats(
                    totalFilesDiscovered = totalDiscovered,
                    candidateFilesTested = 0,
                    duplicateGroupsFound = 0,
                    duplicateFilesCount = 0,
                    totalWastedBytes = 0L,
                    elapsedDurationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1),
                    filesPerSecond = 0.0,
                    megabytesPerSecond = 0.0,
                    algorithmUsed = scanMode.title,
                    unreadableFoldersCount = unreadableFolders.size,
                    sampleUnreadableFolder = unreadableFolders.firstOrNull()
                )
                emit(ScanProgressEvent.Completed(emptyList(), stats))
                return@flow
            }

            // 2. Tier 1: Group by file size
            emit(ScanProgressEvent.Status(ScanStatus.GroupingBySize(totalDiscovered)))

            val sizeBuckets = mutableMapOf<Long, MutableList<ScannedEntry>>()
            for (entry in allCandidateFiles) {
                if (!coroutineContext.isActive) break
                val size = entry.sizeBytes
                if (size >= minFileSizeBytes) {
                    sizeBuckets.getOrPut(size) { mutableListOf() }.add(entry)
                }
            }

            // Filter out buckets with only 1 file
            val collisionBuckets = sizeBuckets.filterValues { it.size >= 2 }
            val totalCandidates = collisionBuckets.values.sumOf { it.size }

            if (totalCandidates == 0) {
                val stats = ScanPerformanceStats(
                    totalFilesDiscovered = totalDiscovered,
                    candidateFilesTested = 0,
                    duplicateGroupsFound = 0,
                    duplicateFilesCount = 0,
                    totalWastedBytes = 0L,
                    elapsedDurationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1),
                    filesPerSecond = (totalDiscovered * 1000.0) / (System.currentTimeMillis() - startTime).coerceAtLeast(1),
                    megabytesPerSecond = 0.0,
                    algorithmUsed = scanMode.title,
                    unreadableFoldersCount = unreadableFolders.size,
                    sampleUnreadableFolder = unreadableFolders.firstOrNull()
                )
                emit(ScanProgressEvent.Completed(emptyList(), stats))
                return@flow
            }

            // 3. Tier 2 & Tier 3: Hashing / Content Comparison
            var processedCount = 0
            var totalBytesHashed = 0L
            val hashGroups = mutableMapOf<String, MutableList<ScannedEntry>>()

            for ((size, filesInBucket) in collisionBuckets) {
                if (!coroutineContext.isActive) break

                if (scanMode == ScanMode.NAME_AND_SIZE) {
                    for (entry in filesInBucket) {
                        val key = "${entry.name.lowercase()}_$size"
                        hashGroups.getOrPut(key) { mutableListOf() }.add(entry)
                        processedCount++
                        totalBytesHashed += size
                    }
                    continue
                }

                // Quick chunk optimization for files > 64KB
                val subBuckets = if (filesInBucket.size > 2 && size > 64 * 1024L) {
                    val chunkMap = mutableMapOf<String, MutableList<ScannedEntry>>()
                    for (entry in filesInBucket) {
                        val chunkKey = computeChunkHash(entry, size, context)
                        chunkMap.getOrPut(chunkKey) { mutableListOf() }.add(entry)
                    }
                    chunkMap.filterValues { it.size >= 2 }
                } else {
                    mapOf("all" to filesInBucket)
                }

                for ((_, candidateSubset) in subBuckets) {
                    for (entry in candidateSubset) {
                        if (!coroutineContext.isActive) break

                        val hashKey = when (scanMode) {
                            ScanMode.HASH_SHA256 -> computeFileHash(entry, "SHA-256", context)
                            ScanMode.HASH_MD5 -> computeFileHash(entry, "MD5", context)
                            ScanMode.CHUNK_SIZE -> computeChunkHash(entry, size, context) + "_$size"
                            ScanMode.NAME_AND_SIZE -> "${entry.name.lowercase()}_$size"
                        }

                        if (hashKey.isNotEmpty()) {
                            hashGroups.getOrPut(hashKey) { mutableListOf() }.add(entry)
                        }

                        processedCount++
                        totalBytesHashed += size

                        val elapsedNow = (System.currentTimeMillis() - startTime).coerceAtLeast(1)
                        val speed = (processedCount * 1000.0) / elapsedNow

                        emit(
                            ScanProgressEvent.Status(
                                ScanStatus.ComputingHashes(
                                    currentIndex = processedCount,
                                    totalCandidates = totalCandidates,
                                    currentFileName = entry.name,
                                    currentFileSize = size,
                                    speedFilesPerSec = speed
                                )
                            )
                        )
                    }
                }
            }

            // 4. Finalize duplicate groups
            val duplicateGroups = mutableListOf<DuplicateGroup>()
            var totalDuplicateFilesCount = 0
            var totalWastedBytes = 0L

            for ((hashKey, entries) in hashGroups) {
                if (entries.size >= 2) {
                    val sortedEntries = entries.sortedBy { it.lastModified }
                    val items = sortedEntries.mapIndexed { index, entry ->
                        val isExternal = isPathExternal(entry.path, externalStoragePaths)
                        DuplicateItem(
                            file = entry.file,
                            path = entry.path,
                            name = entry.name,
                            sizeBytes = entry.sizeBytes,
                            lastModified = entry.lastModified,
                            hash = hashKey,
                            category = FileCategory.fromExtension(entry.extension),
                            isOriginal = index == 0,
                            isSelected = index != 0,
                            folderPath = entry.file.parent ?: "",
                            folderName = entry.file.parentFile?.name ?: "Root",
                            isHidden = entry.name.startsWith(".") || (entry.file.parentFile?.name?.startsWith(".") == true),
                            isExternalStorage = isExternal,
                            contentUriString = entry.contentUriString
                        )
                    }

                    val groupSize = sortedEntries.first().sizeBytes
                    val group = DuplicateGroup(
                        groupKey = hashKey,
                        fileSize = groupSize,
                        items = items,
                        category = items.first().category
                    )
                    duplicateGroups.add(group)
                    totalDuplicateFilesCount += (entries.size - 1)
                    totalWastedBytes += (entries.size - 1) * groupSize
                }
            }

            duplicateGroups.sortByDescending { it.wastedBytes }

            val totalDurationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1)
            val filesPerSec = (totalDiscovered * 1000.0) / totalDurationMs
            val mbPerSec = (totalBytesHashed / (1024.0 * 1024.0)) / (totalDurationMs / 1000.0)

            val stats = ScanPerformanceStats(
                totalFilesDiscovered = totalDiscovered,
                candidateFilesTested = totalCandidates,
                duplicateGroupsFound = duplicateGroups.size,
                duplicateFilesCount = totalDuplicateFilesCount,
                totalWastedBytes = totalWastedBytes,
                elapsedDurationMs = totalDurationMs,
                filesPerSecond = filesPerSec,
                megabytesPerSecond = mbPerSec,
                algorithmUsed = scanMode.title,
                unreadableFoldersCount = unreadableFolders.size,
                sampleUnreadableFolder = unreadableFolders.firstOrNull()
            )

            emit(ScanProgressEvent.Completed(duplicateGroups, stats))
        } catch (e: Exception) {
            emit(ScanProgressEvent.Error(e.message ?: "Pemindaian terhenti karena kesalahan sistem."))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Compare two specific folders (Folder A vs Folder B) efficiently and safely.
     * Supports optional category filtering, recursive vs direct-only mode, and dot/SAF folders.
     */
    fun compareTwoFolders(
        folderA: String,
        folderB: String,
        scanMode: ScanMode = ScanMode.HASH_SHA256,
        includeHiddenFiles: Boolean = true,
        categoryFilter: FileCategory = FileCategory.ALL,
        recursive: Boolean = true,
        context: Context? = null
    ): Flow<ScanProgressEvent> = flow {
        val startTime = System.currentTimeMillis()
        try {
            emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles("Menyiapkan perbandingan folder...", 0)))

            val dirA = File(folderA)
            val dirB = File(folderB)
            val hasSafA = context != null && SafTreeStore.hasSafAccessForPath(context, folderA)
            val hasSafB = context != null && SafTreeStore.hasSafAccessForPath(context, folderB)

            if (!hasSafA && (!dirA.exists() || !dirA.isDirectory)) {
                emit(ScanProgressEvent.Error("Folder A tidak valid atau tidak dapat diakses: ${dirA.name}"))
                return@flow
            }
            if (!hasSafB && (!dirB.exists() || !dirB.isDirectory)) {
                emit(ScanProgressEvent.Error("Folder B tidak valid atau tidak dapat diakses: ${dirB.name}"))
                return@flow
            }
            if (canonicalKey(dirA) == canonicalKey(dirB)) {
                emit(ScanProgressEvent.Error("Folder A dan B adalah folder yang sama! Pilih dua folder berbeda."))
                return@flow
            }

            val filesA = mutableListOf<ScannedEntry>()
            val filesB = mutableListOf<ScannedEntry>()
            val seenA = HashSet<String>()
            val seenB = HashSet<String>()
            val unreadableFolders = LinkedHashSet<String>()

            if (recursive) {
                discoverFilesRecursively(dirA, context, includeHiddenFiles, 1L, categoryFilter, { d, c ->
                    emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles("Folder A: $d", c)))
                }, filesA, seenA, unreadableFolders)
                discoverFilesRecursively(dirB, context, includeHiddenFiles, 1L, categoryFilter, { d, c ->
                    emit(ScanProgressEvent.Status(ScanStatus.DiscoveringFiles("Folder B: $d", c)))
                }, filesB, seenB, unreadableFolders)
            } else {
                discoverDirectFiles(dirA, context, includeHiddenFiles, 1L, categoryFilter, filesA, seenA, unreadableFolders)
                discoverDirectFiles(dirB, context, includeHiddenFiles, 1L, categoryFilter, filesB, seenB, unreadableFolders)
            }

            if (filesA.isEmpty() || filesB.isEmpty()) {
                val stats = ScanPerformanceStats(
                    totalFilesDiscovered = filesA.size + filesB.size,
                    candidateFilesTested = 0,
                    duplicateGroupsFound = 0,
                    duplicateFilesCount = 0,
                    totalWastedBytes = 0L,
                    elapsedDurationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1),
                    filesPerSecond = 0.0,
                    algorithmUsed = "Perbandingan Folder Khusus",
                    unreadableFoldersCount = unreadableFolders.size,
                    sampleUnreadableFolder = unreadableFolders.firstOrNull()
                )
                emit(ScanProgressEvent.Completed(emptyList(), stats))
                return@flow
            }

            val sizeMapA = filesA.groupBy { it.sizeBytes }
            val candidateFilesB = filesB.filter { sizeMapA.containsKey(it.sizeBytes) }
            val totalCandidates = candidateFilesB.size

            val duplicateGroups = mutableListOf<DuplicateGroup>()
            var testedCount = 0

            for (entryB in candidateFilesB) {
                if (!coroutineContext.isActive) break
                val matchingEntriesA = sizeMapA[entryB.sizeBytes] ?: continue
                testedCount++

                emit(
                    ScanProgressEvent.Status(
                        ScanStatus.ComputingHashes(
                            currentIndex = testedCount,
                            totalCandidates = totalCandidates,
                            currentFileName = "${entryB.name} (vs Folder A)",
                            currentFileSize = entryB.sizeBytes,
                            speedFilesPerSec = 0.0
                        )
                    )
                )

                for (entryA in matchingEntriesA) {
                    if (canonicalKey(entryA.file) == canonicalKey(entryB.file)) continue

                    val isMatch = when (scanMode) {
                        ScanMode.NAME_AND_SIZE -> entryA.name.equals(entryB.name, ignoreCase = true)
                        ScanMode.CHUNK_SIZE -> computeChunkHash(entryA, entryA.sizeBytes, context) == computeChunkHash(entryB, entryB.sizeBytes, context)
                        else -> {
                            if (computeChunkHash(entryA, entryA.sizeBytes, context) == computeChunkHash(entryB, entryB.sizeBytes, context)) {
                                val hA = computeFileHash(entryA, "SHA-256", context)
                                val hB = computeFileHash(entryB, "SHA-256", context)
                                hA.isNotEmpty() && hA == hB
                            } else false
                        }
                    }

                    if (isMatch) {
                        val itemA = DuplicateItem(
                            file = entryA.file,
                            path = entryA.path,
                            name = entryA.name,
                            sizeBytes = entryA.sizeBytes,
                            lastModified = entryA.lastModified,
                            category = FileCategory.fromExtension(entryA.extension),
                            isOriginal = true,
                            isSelected = false,
                            folderPath = entryA.file.parent ?: dirA.absolutePath,
                            folderName = entryA.file.parentFile?.name ?: dirA.name,
                            isHidden = entryA.name.startsWith(".") || (entryA.file.parentFile?.name?.startsWith(".") == true),
                            isExternalStorage = isPathExternal(entryA.path),
                            contentUriString = entryA.contentUriString
                        )
                        val itemB = DuplicateItem(
                            file = entryB.file,
                            path = entryB.path,
                            name = entryB.name,
                            sizeBytes = entryB.sizeBytes,
                            lastModified = entryB.lastModified,
                            category = FileCategory.fromExtension(entryB.extension),
                            isOriginal = false,
                            isSelected = true,
                            folderPath = entryB.file.parent ?: dirB.absolutePath,
                            folderName = entryB.file.parentFile?.name ?: dirB.name,
                            isHidden = entryB.name.startsWith(".") || (entryB.file.parentFile?.name?.startsWith(".") == true),
                            isExternalStorage = isPathExternal(entryB.path),
                            contentUriString = entryB.contentUriString
                        )
                        duplicateGroups.add(
                            DuplicateGroup(
                                groupKey = "${entryA.name}_${entryA.sizeBytes}",
                                fileSize = entryA.sizeBytes,
                                items = listOf(itemA, itemB),
                                category = itemA.category
                            )
                        )
                        break
                    }
                }
            }

            val totalDurationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1)
            val stats = ScanPerformanceStats(
                totalFilesDiscovered = filesA.size + filesB.size,
                candidateFilesTested = totalCandidates,
                duplicateGroupsFound = duplicateGroups.size,
                duplicateFilesCount = duplicateGroups.size,
                totalWastedBytes = duplicateGroups.sumOf { it.fileSize },
                elapsedDurationMs = totalDurationMs,
                filesPerSecond = ((filesA.size + filesB.size) * 1000.0) / totalDurationMs,
                algorithmUsed = "Perbandingan Folder (${scanMode.title})",
                unreadableFoldersCount = unreadableFolders.size,
                sampleUnreadableFolder = unreadableFolders.firstOrNull()
            )

            emit(ScanProgressEvent.Completed(duplicateGroups, stats))
        } catch (e: Exception) {
            emit(ScanProgressEvent.Error(e.message ?: "Perbandingan terhenti karena kesalahan sistem."))
        }
    }.flowOn(Dispatchers.IO)

    private fun isPathExternal(path: String, externalRoots: List<String> = emptyList()): Boolean {
        if (externalRoots.any { path.startsWith(it) }) return true
        if (path.contains("Simulated_SDCard")) return true
        if (path.startsWith("/mnt/media_rw/")) return true
        if (path.contains("/storage/") && !path.startsWith("/storage/emulated/")) return true
        return false
    }

    private fun canonicalKey(file: File): String {
        return try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absolutePath
        }
    }

    private fun shouldIncludeFile(
        fileName: String,
        sizeBytes: Long,
        includeHidden: Boolean,
        minSizeBytes: Long,
        categoryFilter: FileCategory
    ): Boolean {
        if (!includeHidden && fileName.startsWith(".") && (fileName.equals(".nomedia", true) || fileName.equals(".DS_Store", true))) {
            return false
        }
        if (sizeBytes < minSizeBytes) return false
        if (categoryFilter != FileCategory.ALL) {
            val ext = fileName.substringAfterLast('.', "").takeIf { fileName.contains('.') && it != fileName } ?: ""
            if (FileCategory.fromExtension(ext) != categoryFilter) return false
        }
        return true
    }

    private fun discoverDirectFiles(
        dir: File,
        context: Context?,
        includeHidden: Boolean,
        minSizeBytes: Long,
        categoryFilter: FileCategory,
        accumulator: MutableList<ScannedEntry>,
        seenCanonicalPaths: MutableSet<String>,
        unreadableFolders: MutableSet<String>
    ) {
        val rawFiles = StorageDetector.listFilesSafely(dir)

        // Fallback to persisted SAF grant if raw listing failed or returned empty on a dot folder
        if (context != null && (rawFiles == null || rawFiles.isEmpty())) {
            val safEntries = SafTreeStore.listChildrenViaSaf(context, dir.absolutePath)
            if (safEntries != null) {
                for (doc in safEntries) {
                    if (doc.isDirectory) continue
                    if (shouldIncludeFile(doc.name, doc.sizeBytes, includeHidden, minSizeBytes, categoryFilter)) {
                        val fileObj = File(doc.path)
                        if (seenCanonicalPaths.add(canonicalKey(fileObj))) {
                            accumulator.add(
                                ScannedEntry(
                                    file = fileObj,
                                    path = doc.path,
                                    name = doc.name,
                                    sizeBytes = doc.sizeBytes,
                                    lastModified = doc.lastModified,
                                    contentUriString = doc.documentUri.toString()
                                )
                            )
                        }
                    }
                }
                return
            }
        }

        if (rawFiles == null) {
            unreadableFolders.add(dir.absolutePath)
            return
        }

        for (f in rawFiles) {
            if (!f.isFile) continue
            val size = try { f.length() } catch (_: Exception) { 0L }
            if (shouldIncludeFile(f.name, size, includeHidden, minSizeBytes, categoryFilter)) {
                if (seenCanonicalPaths.add(canonicalKey(f))) {
                    accumulator.add(
                        ScannedEntry(
                            file = f,
                            path = f.absolutePath,
                            name = f.name,
                            sizeBytes = size,
                            lastModified = try { f.lastModified() } catch (_: Exception) { 0L }
                        )
                    )
                }
            }
        }
    }

    private suspend fun discoverFilesRecursively(
        dir: File,
        context: Context?,
        includeHidden: Boolean,
        minSizeBytes: Long,
        categoryFilter: FileCategory,
        onProgress: suspend (String, Int) -> Unit,
        accumulator: MutableList<ScannedEntry>,
        seenCanonicalPaths: MutableSet<String>,
        unreadableFolders: MutableSet<String>
    ) {
        if (!coroutineContext.isActive) return

        val rawFiles = StorageDetector.listFilesSafely(dir)

        // Fallback to persisted SAF grant if raw listing failed or returned empty (crucial for .folder)
        if (context != null && (rawFiles == null || rawFiles.isEmpty())) {
            val safEntries = SafTreeStore.listChildrenViaSaf(context, dir.absolutePath)
            if (safEntries != null) {
                for (doc in safEntries) {
                    if (!coroutineContext.isActive) return
                    if (doc.isDirectory) {
                        if (doc.name in skippedDevFolders) continue
                        onProgress(doc.name, accumulator.size)
                        discoverFilesRecursively(
                            dir = File(doc.path),
                            context = context,
                            includeHidden = includeHidden,
                            minSizeBytes = minSizeBytes,
                            categoryFilter = categoryFilter,
                            onProgress = onProgress,
                            accumulator = accumulator,
                            seenCanonicalPaths = seenCanonicalPaths,
                            unreadableFolders = unreadableFolders
                        )
                    } else if (shouldIncludeFile(doc.name, doc.sizeBytes, includeHidden, minSizeBytes, categoryFilter)) {
                        val fileObj = File(doc.path)
                        if (seenCanonicalPaths.add(canonicalKey(fileObj))) {
                            accumulator.add(
                                ScannedEntry(
                                    file = fileObj,
                                    path = doc.path,
                                    name = doc.name,
                                    sizeBytes = doc.sizeBytes,
                                    lastModified = doc.lastModified,
                                    contentUriString = doc.documentUri.toString()
                                )
                            )
                        }
                    }
                }
                return
            }
        }

        if (rawFiles == null) {
            if (dir.exists() && dir.isDirectory) {
                unreadableFolders.add(dir.absolutePath)
            }
            return
        }

        for (f in rawFiles) {
            if (!coroutineContext.isActive) return

            if (f.isDirectory) {
                val folderName = f.name
                if (folderName in skippedDevFolders) continue
                onProgress(folderName, accumulator.size)
                discoverFilesRecursively(
                    dir = f,
                    context = context,
                    includeHidden = includeHidden,
                    minSizeBytes = minSizeBytes,
                    categoryFilter = categoryFilter,
                    onProgress = onProgress,
                    accumulator = accumulator,
                    seenCanonicalPaths = seenCanonicalPaths,
                    unreadableFolders = unreadableFolders
                )
            } else if (f.isFile) {
                val size = try { f.length() } catch (_: Exception) { 0L }
                if (shouldIncludeFile(f.name, size, includeHidden, minSizeBytes, categoryFilter)) {
                    if (seenCanonicalPaths.add(canonicalKey(f))) {
                        accumulator.add(
                            ScannedEntry(
                                file = f,
                                path = f.absolutePath,
                                name = f.name,
                                sizeBytes = size,
                                lastModified = try { f.lastModified() } catch (_: Exception) { 0L }
                            )
                        )
                    }
                }
            }
        }
    }

    private fun computeChunkHash(entry: ScannedEntry, fileSize: Long, context: Context?): String {
        val chunkSize = 4096.coerceAtMost(fileSize.toInt().coerceAtLeast(1))
        val uriStr = entry.contentUriString
        if (uriStr != null && context != null) {
            return try {
                val uri = Uri.parse(uriStr)
                val digest = MessageDigest.getInstance("MD5")
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) {
                    pfd.use { fd ->
                        FileInputStream(fd.fileDescriptor).channel.use { channel ->
                            val buffer = ByteBuffer.allocate(chunkSize)
                            val readStart = channel.read(buffer, 0L)
                            if (readStart > 0) {
                                buffer.flip()
                                digest.update(buffer)
                            }
                            if (fileSize > chunkSize) {
                                buffer.clear()
                                val tailPos = (fileSize - chunkSize).coerceAtLeast(0L)
                                val readEnd = channel.read(buffer, tailPos)
                                if (readEnd > 0) {
                                    buffer.flip()
                                    digest.update(buffer)
                                }
                            }
                        }
                    }
                    bytesToHex(digest.digest())
                } else {
                    computeFileHash(entry, "MD5", context).ifEmpty { "${entry.name}_$fileSize" }
                }
            } catch (_: Exception) {
                computeFileHash(entry, "MD5", context).ifEmpty { "${entry.name}_$fileSize" }
            }
        }

        return try {
            val digest = MessageDigest.getInstance("MD5")
            val buffer = ByteArray(chunkSize)

            RandomAccessFile(entry.file, "r").use { raf ->
                raf.seek(0)
                val readStart = raf.read(buffer, 0, chunkSize)
                if (readStart > 0) digest.update(buffer, 0, readStart)

                if (fileSize > chunkSize) {
                    val tailPos = (fileSize - chunkSize).coerceAtLeast(0L)
                    raf.seek(tailPos)
                    val readEnd = raf.read(buffer, 0, chunkSize)
                    if (readEnd > 0) digest.update(buffer, 0, readEnd)
                }
            }

            bytesToHex(digest.digest())
        } catch (_: Exception) {
            "${entry.name}_$fileSize"
        }
    }

    private fun computeFileHash(entry: ScannedEntry, algorithm: String, context: Context?): String {
        val uriStr = entry.contentUriString
        if (uriStr != null && context != null) {
            return try {
                val digest = MessageDigest.getInstance(algorithm)
                val buffer = ByteArray(65536)
                context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        digest.update(buffer, 0, bytesRead)
                    }
                } ?: return ""
                bytesToHex(digest.digest())
            } catch (_: Exception) {
                ""
            }
        }

        return try {
            val digest = MessageDigest.getInstance(algorithm)
            val buffer = ByteArray(65536)
            FileInputStream(entry.file).use { fis ->
                var bytesRead: Int
                while (fis.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            bytesToHex(digest.digest())
        } catch (_: Exception) {
            ""
        }
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val result = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val i = b.toInt() and 0xFF
            result.append(hexChars[i shr 4])
            result.append(hexChars[i and 0x0F])
        }
        return result.toString()
    }
}

sealed interface ScanProgressEvent {
    data class Status(val status: ScanStatus) : ScanProgressEvent
    data class Completed(val groups: List<DuplicateGroup>, val stats: ScanPerformanceStats) : ScanProgressEvent
    data class Error(val message: String) : ScanProgressEvent
}
