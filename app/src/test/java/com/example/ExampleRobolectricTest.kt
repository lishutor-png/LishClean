package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.DuplicateRepository
import com.example.model.DuplicateItem
import com.example.model.FileCategory
import com.example.model.ScanMode
import com.example.model.StorageType
import com.example.scanner.DuplicateScannerEngine
import com.example.scanner.SampleDataGenerator
import com.example.scanner.ScanProgressEvent
import com.example.scanner.StorageDetector
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun readStringFromContext_shouldReturnLishClean() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("LishClean", appName)
    }

    @Test
    fun fileCategory_detectsExtensionsAccurately() {
        assertEquals(FileCategory.IMAGES, FileCategory.fromExtension("jpg"))
        assertEquals(FileCategory.IMAGES, FileCategory.fromExtension("png"))
        assertEquals(FileCategory.VIDEOS, FileCategory.fromExtension("mp4"))
        assertEquals(FileCategory.AUDIO, FileCategory.fromExtension("mp3"))
        assertEquals(FileCategory.DOCUMENTS, FileCategory.fromExtension("pdf"))
        assertEquals(FileCategory.ARCHIVES, FileCategory.fromExtension("zip"))
        assertEquals(FileCategory.APKS, FileCategory.fromExtension("apk"))
    }

    @Test
    fun storageDetector_detectsInternalVolumes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val volumes = StorageDetector.detectStorageVolumes(context)
        assertTrue("Storage volumes should not be empty", volumes.isNotEmpty())
        val internalVol = volumes.find { !it.isRemovable }
        assertNotNull("Primary internal storage should be detected", internalVol)
    }

    @Test
    fun dotFolderScan_scansFilesInFoldersStartingWithDot() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baseDir = File(context.filesDir, "test_dot_folders")
        baseDir.mkdirs()

        // Create folder starting with dot
        val dotFolder = File(baseDir, ".namaFolder")
        dotFolder.mkdirs()

        val normalFolder = File(baseDir, "FolderBiasa")
        normalFolder.mkdirs()

        // Write identical file in .namaFolder and normalFolder
        val fileInDot = File(dotFolder, "dokumen_penting.pdf")
        val fileInNormal = File(normalFolder, "dokumen_penting_copy.pdf")
        val content = "%PDF-1.4 Identical duplicate test inside .namaFolder LishClean %%EOF"
        fileInDot.writeText(content)
        fileInNormal.writeText(content)

        // Scan base directory
        val completedEvent = DuplicateScannerEngine.scanFolders(
            targetFolders = listOf(baseDir.absolutePath),
            scanMode = ScanMode.HASH_SHA256,
            includeHiddenFiles = true
        ).last()

        assertTrue(completedEvent is ScanProgressEvent.Completed)
        val completed = completedEvent as ScanProgressEvent.Completed
        assertTrue("Should detect duplicate group containing file from .namaFolder", completed.groups.isNotEmpty())

        val foundPaths = completed.groups.flatMap { it.items }.map { it.path }
        assertTrue("Should scan and find file inside .namaFolder", foundPaths.contains(fileInDot.absolutePath))
        assertTrue("Should scan and find copy in normalFolder", foundPaths.contains(fileInNormal.absolutePath))
    }

    @Test
    fun dualStorageScan_scansInternalAndExternalSimultaneously() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // 1. Generate internal sample duplicates
        val internalPath = SampleDataGenerator.generateSampleDuplicates(context)

        // 2. Generate external (SD Card) sample duplicates
        val externalPath = StorageDetector.createSimulatedExternalStorage(context)

        val internalDir = File(internalPath)
        val externalDir = File(externalPath)
        assertTrue("Internal test directory should exist", internalDir.exists())
        assertTrue("External test directory should exist", externalDir.exists())

        // 3. Scan BOTH internal and external simultaneously
        val completedEvent = DuplicateScannerEngine.scanFolders(
            targetFolders = listOf(internalPath, externalPath),
            scanMode = ScanMode.HASH_SHA256,
            includeHiddenFiles = true,
            externalStoragePaths = listOf(externalPath)
        ).last()

        assertTrue(completedEvent is ScanProgressEvent.Completed)
        val completed = completedEvent as ScanProgressEvent.Completed
        assertTrue("Should detect duplicate groups across storages", completed.groups.isNotEmpty())

        val allItems = completed.groups.flatMap { it.items }
        val hasExternalItem = allItems.any { it.isExternalStorage }
        val hasInternalItem = allItems.any { !it.isExternalStorage }

        assertTrue("Should contain items flagged as internal memory", hasInternalItem)
        assertTrue("Should contain items flagged as external memory (SD Card)", hasExternalItem)
    }

    @Test
    fun directDeletionWorkflow_shouldFreeSpaceDirectly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = DuplicateRepository(context)

        // Create test duplicate file
        val testDir = File(context.filesDir, "test_duplicates")
        testDir.mkdirs()
        val duplicateFile = File(testDir, "test_duplicate.txt")
        duplicateFile.writeText("Duplicate content in LishClean to be directly deleted")

        val duplicateItem = DuplicateItem(
            file = duplicateFile,
            isSelected = true
        )

        // Directly delete duplicate
        val deletionResult = repo.deleteFilesDirectly(listOf(duplicateItem))
        assertEquals(1, deletionResult.successCount)
        assertFalse("Duplicate file should have been deleted directly", duplicateFile.exists())
    }

    @Test
    fun compareSpecificFolders_findsMatchesAcrossCustomFolders() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baseDir = File(context.filesDir, "test_custom_compare")
        baseDir.mkdirs()

        val folderA = File(baseDir, "FolderKhususA").apply { mkdirs() }
        val folderB = File(baseDir, "FolderKhususB").apply { mkdirs() }

        val fileA = File(folderA, "data_keuangan.xlsx")
        val fileB = File(folderB, "data_keuangan_backup.xlsx")
        val content = "Identical spreadsheet data for compare specific folder test"
        fileA.writeText(content)
        fileB.writeText(content)

        val completedEvent = DuplicateScannerEngine.compareTwoFolders(
            folderA = folderA.absolutePath,
            folderB = folderB.absolutePath,
            scanMode = ScanMode.HASH_SHA256,
            includeHiddenFiles = true,
            categoryFilter = FileCategory.ALL,
            recursive = true
        ).last()

        assertTrue(completedEvent is ScanProgressEvent.Completed)
        val completed = completedEvent as ScanProgressEvent.Completed
        assertEquals(1, completed.groups.size)
        assertEquals(fileA.name, completed.groups.first().items.first().name)
        assertTrue(completed.groups.first().items.any { it.path == fileB.absolutePath })
    }

    @Test
    fun nonRecursiveScan_scansOnlyDirectFilesInSelectedFolder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baseDir = File(context.filesDir, "test_non_recursive").apply {
            deleteRecursively()
            mkdirs()
        }
        val nestedDir = File(baseDir, "SubfolderDalam").apply { mkdirs() }

        val content = "Duplicate payload for direct-only vs nested subfolder scan test"
        val directFile1 = File(baseDir, "direct_1.txt").apply { writeText(content) }
        val directFile2 = File(baseDir, "direct_2.txt").apply { writeText(content) }
        val nestedFile = File(nestedDir, "nested_copy.txt").apply { writeText(content) }

        val completedEvent = DuplicateScannerEngine.scanFolders(
            targetFolders = listOf(baseDir.absolutePath),
            scanMode = ScanMode.HASH_SHA256,
            includeHiddenFiles = true,
            recursive = false
        ).last()

        assertTrue(completedEvent is ScanProgressEvent.Completed)
        val completed = completedEvent as ScanProgressEvent.Completed
        assertEquals(1, completed.groups.size)
        val foundPaths = completed.groups.flatMap { it.items }.map { it.path }.toSet()
        assertTrue(foundPaths.contains(directFile1.absolutePath))
        assertTrue(foundPaths.contains(directFile2.absolutePath))
        assertFalse("Nested subfolder file should be skipped when recursive=false", foundPaths.contains(nestedFile.absolutePath))
    }

    @Test
    fun overlappingTargetFolders_deduplicatesCanonicalPaths() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parentDir = File(context.filesDir, "test_overlap_parent").apply {
            deleteRecursively()
            mkdirs()
        }
        val childDir = File(parentDir, "ChildSubfolder").apply { mkdirs() }

        val uniqueFile = File(childDir, "only_one_unique_file.txt").apply {
            writeText("This unique file must never be reported as a duplicate of itself!")
        }

        val completedEvent = DuplicateScannerEngine.scanFolders(
            targetFolders = listOf(parentDir.absolutePath, childDir.absolutePath),
            scanMode = ScanMode.HASH_SHA256,
            includeHiddenFiles = true,
            recursive = true
        ).last()

        assertTrue(completedEvent is ScanProgressEvent.Completed)
        val completed = completedEvent as ScanProgressEvent.Completed
        assertEquals("Unique file in overlapping parent+child selection must not self-duplicate", 0, completed.groups.size)
        assertEquals(1, completed.stats.totalFilesDiscovered)
        assertTrue(uniqueFile.exists())
    }
}
