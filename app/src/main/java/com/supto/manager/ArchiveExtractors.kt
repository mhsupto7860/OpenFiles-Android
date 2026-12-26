package com.supto.manager

import android.content.Context
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Archive
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean

private fun rollbackArchiveItems(items: List<DocumentFile>) {
    items.asReversed().forEach { item ->
        runCatching {
            if (item.isDirectory) item.listFiles().forEach { child ->
                if (child.isDirectory) deleteTreeLocally(child)
                else child.delete()
            }
            item.delete()
        }
    }
}

private fun deleteTreeLocally(item: DocumentFile): Boolean = runCatching {
    if (item.isDirectory) {
        item.listFiles().forEach { child -> if (!deleteTreeLocally(child)) return false }
    }
    item.delete()
}.getOrDefault(false)

private const val MAX_ARCHIVE_ENTRIES = 10_000
private const val MAX_UNPACKED_BYTES = 1024L * 1024L * 1024L

private fun ensureArchiveDirectory(
    parent: DocumentFile,
    name: String,
    created: MutableList<DocumentFile>
): DocumentFile {
    val existing = findChildIgnoreCase(parent, name)
    require(existing == null || existing.isDirectory) { "A file blocks folder $name" }
    return existing ?: (parent.createDirectory(name) ?: error("Cannot create folder $name"))
        .also { created.add(it) }
}

private fun ensureArchiveParent(
    destination: DocumentFile,
    parts: List<String>,
    created: MutableList<DocumentFile>
): DocumentFile {
    var parent = destination
    parts.dropLast(1).forEach { name ->
        parent = ensureArchiveDirectory(parent, name, created)
    }
    return parent
}

private fun copyArchiveEntry(
    context: Context,
    parent: DocumentFile,
    name: String,
    source: InputStream,
    created: MutableList<DocumentFile>,
    currentBytes: Long,
    cancelled: AtomicBoolean
): Long {
    check(!cancelled.get()) { "Operation cancelled" }
    require(findChildIgnoreCase(parent, name) == null) { "An item named $name already exists" }
    val extension = name.substringAfterLast('.', "").lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    val target = parent.createFile(mime, name) ?: error("Cannot create file $name")
    created.add(target)

    var totalBytes = currentBytes
    source.use { input ->
        val output = context.contentResolver.openOutputStream(target.uri) ?: error("Cannot write file $name")
        output.use { sink ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                check(!cancelled.get()) { "Operation cancelled" }
                val read = input.read(buffer)
                if (read < 0) break
                totalBytes += read
                require(totalBytes <= MAX_UNPACKED_BYTES) { "Archive expands beyond 1 GiB safety limit" }
                sink.write(buffer, 0, read)
            }
            sink.flush()
        }
    }
    return totalBytes
}

internal fun unrarInto(
    context: Context,
    archive: DocumentFile,
    destination: DocumentFile,
    cancelled: AtomicBoolean
): Int {
    val created = mutableListOf<DocumentFile>()
    var count = 0
    var totalBytes = 0L
    try {
        val input = context.contentResolver.openInputStream(archive.uri) ?: error("Cannot read RAR archive")
        input.use { stream ->
            Archive(stream).use { rar ->
                while (true) {
                    check(!cancelled.get()) { "Operation cancelled" }
                    val header = rar.nextFileHeader() ?: break
                    val parts = safeZipEntrySegments(header.getFileNameString())
                    val parent = ensureArchiveParent(destination, parts, created)
                    val name = parts.last()
                    if (header.isDirectory) {
                        ensureArchiveDirectory(parent, name, created)
                    } else {
                        val entryStream = rar.getInputStream(header) ?: error("Cannot read RAR entry $name")
                        totalBytes = copyArchiveEntry(context, parent, name, entryStream, created, totalBytes, cancelled)
                    }
                    count++
                    require(count <= MAX_ARCHIVE_ENTRIES) { "Archive has too many entries" }
                }
            }
        }
        return count
    } catch (error: Exception) {
        rollbackArchiveItems(created)
        throw error
    }
}

internal fun un7zInto(
    context: Context,
    archive: DocumentFile,
    destination: DocumentFile,
    cancelled: AtomicBoolean
): Int {
    val created = mutableListOf<DocumentFile>()
    val tempArchive = File.createTempFile("supto-manager-", ".7z", context.cacheDir)
    var count = 0
    var totalBytes = 0L
    try {
        val input = context.contentResolver.openInputStream(archive.uri) ?: error("Cannot read 7z archive")
        input.use { source ->
            FileOutputStream(tempArchive).use { sink ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    check(!cancelled.get()) { "Operation cancelled" }
                    val read = source.read(buffer)
                    if (read < 0) break
                    sink.write(buffer, 0, read)
                }
                sink.flush()
            }
        }

        check(Build.VERSION.SDK_INT >= 24) { "7z extraction requires Android 7.0 or later" }
        RandomAccessFile(tempArchive, "r").use { randomAccess ->
            SevenZFile.builder()
                .setSeekableByteChannel(randomAccess.channel)
                .setMaxMemoryLimitKb(256 * 1024)
                .get()
                .use { sevenZ ->
                    while (true) {
                        check(!cancelled.get()) { "Operation cancelled" }
                        val entry = sevenZ.getNextEntry() ?: break
                        val parts = safeZipEntrySegments(entry.name)
                        val parent = ensureArchiveParent(destination, parts, created)
                        val name = parts.last()
                        if (entry.isDirectory) {
                            ensureArchiveDirectory(parent, name, created)
                        } else {
                            val entryStream = sevenZ.getInputStream(entry) ?: error("Cannot read 7z entry $name")
                            totalBytes = copyArchiveEntry(context, parent, name, entryStream, created, totalBytes, cancelled)
                        }
                        count++
                        require(count <= MAX_ARCHIVE_ENTRIES) { "Archive has too many entries" }
                    }
                }
        }
        return count
    } catch (error: Exception) {
        created.asReversed().forEach { runCatching { deleteTree(it) } }
        throw error
    } finally {
        runCatching { tempArchive.delete() }
    }
}
