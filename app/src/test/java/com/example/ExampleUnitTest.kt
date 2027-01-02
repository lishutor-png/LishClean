package com.example

import com.example.model.ScanMode
import com.example.scanner.DuplicateScannerEngine
import com.example.scanner.ScanProgressEvent
import com.example.scanner.StorageDetector
import com.example.scanner.VideoThumbnailLoader
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun nonRecursiveScan_scansOnlyDirectFiles() = runBlocking {
        val baseDir = Files.createTempDirectory("lishclean_nonrec_").toFile()
        try {
            val nestedDir = File(baseDir, "SubfolderDalam").apply { mkdirs() }
            val content = "Duplicate payload for direct-only vs nested subfolder scan test"
            val direct1 = File(baseDir, "direct_1.txt").apply { writeText(content) }
            val direct2 = File(baseDir, "direct_2.txt").apply { writeText(content) }
            val nested = File(nestedDir, "nested_copy.txt").apply { writeText(content) }

            val event = DuplicateScannerEngine.scanFolders(
                targetFolders = listOf(baseDir.absolutePath),
                scanMode = ScanMode.HASH_SHA256,
                includeHiddenFiles = true,
                recursive = false
            ).last()

            assertTrue(event is ScanProgressEvent.Completed)
            val completed = event as ScanProgressEvent.Completed
            assertEquals(1, completed.groups.size)
            val paths = completed.groups.flatMap { it.items }.map { it.path }.toSet()
            assertTrue(paths.contains(direct1.absolutePath))
            assertTrue(paths.contains(direct2.absolutePath))
            assertFalse(paths.contains(nested.absolutePath))
        } finally {
            baseDir.deleteRecursively()
        }
    }

    @Test
    fun overlappingFolders_deduplicatesCanonicalPaths() = runBlocking {
        val parentDir = Files.createTempDirectory("lishclean_overlap_").toFile()
        try {
            val childDir = File(parentDir, "ChildSubfolder").apply { mkdirs() }
            File(childDir, "only_one_unique_file.txt").apply {
                writeText("This unique file must never self-duplicate!")
            }

            val event = DuplicateScannerEngine.scanFolders(
                targetFolders = listOf(parentDir.absolutePath, childDir.absolutePath),
                scanMode = ScanMode.HASH_SHA256,
                includeHiddenFiles = true,
                recursive = true
            ).last()

            assertTrue(event is ScanProgressEvent.Completed)
            val completed = event as ScanProgressEvent.Completed
            assertEquals(0, completed.groups.size)
            assertEquals(1, completed.stats.totalFilesDiscovered)
        } finally {
            parentDir.deleteRecursively()
        }
    }

    @Test
    fun listSubfolders_respectsShowHiddenAndOrdersDotFoldersLast() {
        val root = Files.createTempDirectory("lishclean_sub_").toFile()
        try {
            File(root, "Zebra").mkdirs()
            File(root, "Alpha").mkdirs()
            File(root, ".secret").mkdirs()
            File(root, ".git").mkdirs()

            val withHidden = StorageDetector.listSubfolders(root, showHidden = true)
            assertEquals(listOf("Alpha", "Zebra", ".secret"), withHidden.map { it.name })
            assertTrue(withHidden.last().isDotFolder)

            val withoutHidden = StorageDetector.listSubfolders(root, showHidden = false)
            assertEquals(listOf("Alpha", "Zebra"), withoutHidden.map { it.name })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dotFolderContents_readsFilesAndNestedDotSubfolders() = runBlocking {
        val root = Files.createTempDirectory("lishclean_dotdeep_").toFile()
        try {
            val dotFolder = File(root, ".folder").apply { mkdirs() }
            val nestedDot = File(dotFolder, ".subhidden").apply { mkdirs() }
            val payload = "Identical file stored inside hidden .folder and nested .subhidden"
            val f1 = File(dotFolder, "rahasia.jpg").apply { writeText(payload) }
            val f2 = File(nestedDot, "rahasia_copy.jpg").apply { writeText(payload) }

            val contents = StorageDetector.readDirectoryContents(context = null, dir = dotFolder, showHidden = true)
            assertTrue(contents.isReadable)
            assertEquals(1, contents.subfolders.size)
            assertEquals(".subhidden", contents.subfolders.first().name)
            assertEquals(1, contents.files.size)
            assertEquals("rahasia.jpg", contents.files.first().name)

            val event = DuplicateScannerEngine.scanFolders(
                targetFolders = listOf(dotFolder.absolutePath),
                scanMode = ScanMode.HASH_SHA256,
                includeHiddenFiles = true,
                recursive = true
            ).last()

            assertTrue(event is ScanProgressEvent.Completed)
            val completed = event as ScanProgressEvent.Completed
            assertEquals(1, completed.groups.size)
            val foundPaths = completed.groups.flatMap { it.items }.map { it.path }.toSet()
            assertTrue(foundPaths.contains(f1.absolutePath))
            assertTrue(foundPaths.contains(f2.absolutePath))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun videoDurationFormatter_formatsMmSsAndHhMmSs() {
        assertEquals("", VideoThumbnailLoader.formatDuration(0L))
        assertEquals("", VideoThumbnailLoader.formatDuration(-500L))
        assertEquals("00:09", VideoThumbnailLoader.formatDuration(9_000L))
        assertEquals("01:05", VideoThumbnailLoader.formatDuration(65_000L))
        assertEquals("1:01:01", VideoThumbnailLoader.formatDuration(3_661_000L))
    }
}
