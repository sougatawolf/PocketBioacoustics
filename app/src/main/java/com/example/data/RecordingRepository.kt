package com.example.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.audio.AudioMetadataParser
import com.example.audio.GpsCoordinate
import com.example.audio.RecordingFileFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class PublishedSegmentResult(
    val fileName: String,
    val contentUri: Uri? = null,
    val fallbackNotice: String? = null
)

class RecordingRepository(private val context: Context) {

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val publishMutex = Mutex()

    private val _recordings = MutableStateFlow<List<RecordingFile>>(emptyList())
    val recordings: StateFlow<List<RecordingFile>> = _recordings.asStateFlow()

    @Volatile
    private var customTreeUriString: String? = null

    @Volatile
    private var customFolderLabel: String? = null

    private val gpsLock = Any()
    private val publishedNameByStagingName = ConcurrentHashMap<String, String>()

    private val gpsIndexFile: File
        get() = File(context.filesDir, "recording_gps_tags.json")

    fun setDestinationConfig(treeUri: String?, folderLabel: String?) {
        customTreeUriString = treeUri?.takeIf { it.isNotBlank() }
        customFolderLabel = folderLabel?.takeIf { it.isNotBlank() }
    }

    fun isCustomFolderActive(): Boolean = !customTreeUriString.isNullOrBlank()

    fun activeFolderDisplayPath(): String {
        return RecordingsFolderNaming.formatDisplayPath(
            customTreeUri = customTreeUriString,
            customLabel = customFolderLabel
        )
    }

    fun resolveTreeDisplayLabel(treeUri: Uri): String {
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.trim()
                    val parsed = RecordingsFolderNaming.extractTreeFolderLabel(treeUri.toString())
                    if (parsed != "Custom Folder/" && parsed != "Internal Storage/") {
                        return parsed
                    }
                    if (!name.isNullOrEmpty()) {
                        return "$name/"
                    }
                }
            }
        } catch (_: Exception) {
        }
        return RecordingsFolderNaming.extractTreeFolderLabel(treeUri.toString())
    }

    fun stagingDirectory(): File {
        val dir = File(context.filesDir, "staging_segments")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun inspectCacheDirectory(): File {
        val dir = File(context.cacheDir, "recording_inspect_cache")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun recordingsDirectory(): File {
        val externalMusic = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        val dir = if (externalMusic != null) {
            File(externalMusic, RecordingsFolderNaming.SUBFOLDER_NAME)
        } else {
            File(context.filesDir, RecordingsFolderNaming.SUBFOLDER_NAME)
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun legacyWaveLoopDirectories(): List<File> {
        val dirs = ArrayList<File>(3)
        context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let {
            val oldExternal = File(it, "WaveLoop")
            if (oldExternal.exists() && oldExternal.isDirectory) dirs.add(oldExternal)
        }
        val oldInternal = File(context.filesDir, "WaveLoop")
        if (oldInternal.exists() && oldInternal.isDirectory) dirs.add(oldInternal)
        val newLocalFallback = recordingsDirectory()
        if (newLocalFallback.exists() && newLocalFallback.isDirectory) dirs.add(newLocalFallback)
        return dirs.distinctBy { it.absolutePath }
    }

    fun storageStatDirectory(): File {
        val publicExt = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        return if (publicExt != null && publicExt.exists()) {
            publicExt
        } else {
            recordingsDirectory()
        }
    }

    fun createSegmentFile(format: RecordingFileFormat = RecordingFileFormat.WAV): File {
        val ext = format.extension
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = stagingDirectory()
        var candidate = File(dir, "$timestamp.$ext")
        var collision = 1
        while (candidate.exists()) {
            candidate = File(dir, "${timestamp}_$collision.$ext")
            collision++
        }
        return candidate
    }

    fun clearSessionStagingMappings() {
        publishedNameByStagingName.clear()
    }

    fun saveGpsTagForFile(file: File, coordinate: GpsCoordinate) {
        val targetFileName = publishedNameByStagingName[file.name] ?: file.name
        saveGpsTagForName(targetFileName, coordinate)
    }

    private fun saveGpsTagForName(fileName: String, coordinate: GpsCoordinate) {
        synchronized(gpsLock) {
            val root = readGpsIndexLocked()
            val entry = JSONObject().apply {
                put("lat", coordinate.latitude)
                put("lon", coordinate.longitude)
                coordinate.accuracyMeters?.let { put("acc", it.toDouble()) }
                put("ts", coordinate.capturedAtMs)
            }
            root.put(fileName, entry)
            writeGpsIndexLocked(root)
        }
    }

    private fun migrateGpsTagName(oldFileName: String, newFileName: String) {
        if (oldFileName == newFileName) return
        synchronized(gpsLock) {
            val root = readGpsIndexLocked()
            if (root.has(oldFileName)) {
                val existing = root.opt(oldFileName)
                root.remove(oldFileName)
                if (existing != null) {
                    root.put(newFileName, existing)
                }
                writeGpsIndexLocked(root)
            }
        }
    }

    fun enqueuePublishCompletedSegment(
        stagingFile: File,
        format: RecordingFileFormat,
        onPublished: (PublishedSegmentResult) -> Unit
    ) {
        repoScope.launch {
            val result = publishCompletedSegment(stagingFile, format)
            onPublished(result)
            refresh(activeRecordingPath = null)
        }
    }

    suspend fun publishCompletedSegment(
        stagingFile: File,
        format: RecordingFileFormat
    ): PublishedSegmentResult {
        return withContext(Dispatchers.IO) {
            publishMutex.withLock {
                if (!stagingFile.exists() || stagingFile.length() <= 42L) {
                    runCatching { stagingFile.delete() }
                    return@withLock PublishedSegmentResult(fileName = stagingFile.name)
                }

                val desiredName = stagingFile.name
                val treeUri = customTreeUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (treeUri != null) {
                    val safResult = tryPublishToSafTree(stagingFile, format, treeUri, desiredName)
                    if (safResult != null) {
                        publishedNameByStagingName[stagingFile.name] = safResult.fileName
                        migrateGpsTagName(stagingFile.name, safResult.fileName)
                        runCatching { stagingFile.delete() }
                        return@withLock safResult
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val mediaResult = tryPublishToMediaStore(stagingFile, format, desiredName)
                    if (mediaResult != null) {
                        publishedNameByStagingName[stagingFile.name] = mediaResult.fileName
                        migrateGpsTagName(stagingFile.name, mediaResult.fileName)
                        runCatching { stagingFile.delete() }
                        val notice = if (treeUri != null) {
                            "Custom folder unavailable; saved to ${defaultMediaRelativePath()}/"
                        } else {
                            null
                        }
                        return@withLock mediaResult.copy(fallbackNotice = notice)
                    }
                }

                val fallbackDir = recordingsDirectory()
                val fallbackFile = uniqueLocalFile(fallbackDir, desiredName, format)
                val moved = stagingFile.renameTo(fallbackFile) || runCatching {
                    stagingFile.inputStream().use { input ->
                        fallbackFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    stagingFile.delete()
                    true
                }.getOrDefault(false)

                val finalName = if (moved) fallbackFile.name else stagingFile.name
                publishedNameByStagingName[stagingFile.name] = finalName
                migrateGpsTagName(stagingFile.name, finalName)
                PublishedSegmentResult(
                    fileName = finalName,
                    contentUri = null,
                    fallbackNotice = if (treeUri != null) {
                        "Custom folder unavailable; saved locally as $finalName"
                    } else {
                        null
                    }
                )
            }
        }
    }

    private fun tryPublishToSafTree(
        stagingFile: File,
        format: RecordingFileFormat,
        treeUri: Uri,
        desiredName: String
    ): PublishedSegmentResult? {
        return try {
            val resolver = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val existingNames = querySafChildNames(treeUri, treeDocId)
            val targetName = pickUniqueFileName(desiredName, format, existingNames)

            val createdUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                format.mimeType,
                targetName
            ) ?: return null

            val copied = resolver.openOutputStream(createdUri, "w")?.use { out ->
                stagingFile.inputStream().use { input ->
                    input.copyTo(out)
                }
                out.flush()
                true
            } ?: false

            if (!copied) {
                runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
                return null
            }

            val actualName = querySingleDocumentDisplayName(createdUri) ?: targetName
            PublishedSegmentResult(fileName = actualName, contentUri = createdUri)
        } catch (_: Exception) {
            null
        }
    }

    private fun tryPublishToMediaStore(
        stagingFile: File,
        format: RecordingFileFormat,
        desiredName: String
    ): PublishedSegmentResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relPath = defaultMediaRelativePath()
        val existingNames = queryMediaStoreDisplayNames(relPath)
        val targetName = pickUniqueFileName(desiredName, format, existingNames)

        val candidateUrisAndMimes = buildList {
            add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to format.mimeType)
            if (format == RecordingFileFormat.AIFF) {
                add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "audio/x-aiff")
            }
            add(MediaStore.Files.getContentUri("external") to format.mimeType)
        }

        for ((collectionUri, mimeType) in candidateUrisAndMimes) {
            var insertedUri: Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, targetName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                insertedUri = resolver.insert(collectionUri, values) ?: continue
                val copied = resolver.openOutputStream(insertedUri, "w")?.use { out ->
                    stagingFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                    true
                } ?: false

                if (!copied) {
                    runCatching { resolver.delete(insertedUri, null, null) }
                    continue
                }

                val finalizeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
                val actualName = queryMediaStoreDisplayName(insertedUri) ?: targetName
                return PublishedSegmentResult(fileName = actualName, contentUri = insertedUri)
            } catch (_: Exception) {
                insertedUri?.let { uri ->
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
        return null
    }

    suspend fun refresh(activeRecordingPath: String? = null) {
        val list = withContext(Dispatchers.IO) {
            publishMutex.withLock {
                val gpsTags = synchronized(gpsLock) { readGpsMapLocked() }
                val activeInspectFiles = HashSet<String>()
                val items = ArrayList<RecordingFile>()

                val treeUri = customTreeUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
                if (treeUri != null) {
                    items.addAll(loadFromSafTree(treeUri, gpsTags, activeInspectFiles))
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        items.addAll(loadFromMediaStore(gpsTags, activeInspectFiles))
                    }
                    val localDirs = legacyWaveLoopDirectories()
                    val seenLocalPaths = HashSet<String>()
                    for (dir in localDirs) {
                        val files = dir.listFiles { file ->
                            file.isFile &&
                                file.extension.lowercase() in RecordingFileFormat.SUPPORTED_EXTENSIONS &&
                                file.absolutePath != activeRecordingPath &&
                                file.length() > 42L
                        } ?: continue
                        for (file in files) {
                            if (!seenLocalPaths.add(file.absolutePath)) continue
                            val meta = AudioMetadataParser.parse(file) ?: continue
                            val gps = gpsTags[file.name]
                            items.add(
                                RecordingFile(
                                    path = file.absolutePath,
                                    file = file,
                                    displayName = file.nameWithoutExtension,
                                    createdAtMs = file.lastModified(),
                                    durationMs = meta.durationMs,
                                    sizeBytes = file.length(),
                                    sampleRateHz = meta.sampleRateHz,
                                    channels = meta.channels,
                                    bitsPerSample = meta.bitsPerSample,
                                    format = meta.format,
                                    latitude = gps?.latitude,
                                    longitude = gps?.longitude,
                                    gpsAccuracyMeters = gps?.accuracyMeters,
                                    contentUri = null,
                                    isSafDocument = false,
                                    fileExtension = file.extension.ifEmpty { meta.format.extension }
                                )
                            )
                        }
                    }
                }

                pruneInspectCache(activeInspectFiles)
                items.sortedByDescending { it.createdAtMs }
            }
        }
        _recordings.value = list
    }

    private fun loadFromSafTree(
        treeUri: Uri,
        gpsTags: Map<String, GpsCoordinate>,
        activeInspectFiles: MutableSet<String>
    ): List<RecordingFile> {
        val results = ArrayList<RecordingFile>()
        try {
            val resolver = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    if (docId.isNullOrBlank() || name.isNullOrBlank()) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
                    if (ext !in RecordingFileFormat.SUPPORTED_EXTENSIONS) continue

                    val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    if (sizeBytes in 1L..42L) continue

                    val modifiedMs = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val cached = ensureLocalInspectFile(docUri, name, sizeBytes, modifiedMs) ?: continue
                    if (cached.length() <= 42L) continue
                    val meta = AudioMetadataParser.parse(cached) ?: continue
                    activeInspectFiles.add(cached.absolutePath)

                    val baseName = name.substringBeforeLast('.', missingDelimiterValue = name)
                    val gps = gpsTags[name]
                    results.add(
                        RecordingFile(
                            path = docUri.toString(),
                            file = cached,
                            displayName = baseName,
                            createdAtMs = if (modifiedMs > 0L) modifiedMs else cached.lastModified(),
                            durationMs = meta.durationMs,
                            sizeBytes = if (sizeBytes > 0L) sizeBytes else cached.length(),
                            sampleRateHz = meta.sampleRateHz,
                            channels = meta.channels,
                            bitsPerSample = meta.bitsPerSample,
                            format = meta.format,
                            latitude = gps?.latitude,
                            longitude = gps?.longitude,
                            gpsAccuracyMeters = gps?.accuracyMeters,
                            contentUri = docUri,
                            isSafDocument = true,
                            fileExtension = ext.ifEmpty { meta.format.extension }
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    private fun loadFromMediaStore(
        gpsTags: Map<String, GpsCoordinate>,
        activeInspectFiles: MutableSet<String>
    ): List<RecordingFile> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val resolver = context.contentResolver
        val relPath = defaultMediaRelativePath()
        val seenUris = HashSet<String>()
        val results = ArrayList<RecordingFile>()

        val collections = listOf(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Files.getContentUri("external")
        )
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_PENDING
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        val selectionArgs = arrayOf("$relPath%")

        for (collection in collections) {
            try {
                resolver.query(
                    collection,
                    projection,
                    selection,
                    selectionArgs,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)

                    while (cursor.moveToNext()) {
                        val id = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        if (id < 0L || name.isNullOrBlank()) continue

                        val rowRel = if (relIdx >= 0) cursor.getString(relIdx) else ""
                        if (!rowRel.trimEnd('/').equals(relPath.trimEnd('/'), ignoreCase = true)) {
                            continue
                        }

                        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
                        if (ext !in RecordingFileFormat.SUPPORTED_EXTENSIONS) continue

                        val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        if (sizeBytes in 1L..42L) continue

                        val itemUri = ContentUris.withAppendedId(collection, id)
                        // Deduplicate across Audio and Files collections by id + filename
                        val dedupeKey = "$id|$name"
                        if (!seenUris.add(dedupeKey)) continue

                        val modSec = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val modifiedMs = if (modSec > 0L) modSec * 1000L else 0L
                        val cached = ensureLocalInspectFile(itemUri, name, sizeBytes, modifiedMs) ?: continue
                        if (cached.length() <= 42L) continue

                        val meta = AudioMetadataParser.parse(cached) ?: continue
                        activeInspectFiles.add(cached.absolutePath)

                        val baseName = name.substringBeforeLast('.', missingDelimiterValue = name)
                        val gps = gpsTags[name]
                        results.add(
                            RecordingFile(
                                path = itemUri.toString(),
                                file = cached,
                                displayName = baseName,
                                createdAtMs = if (modifiedMs > 0L) modifiedMs else cached.lastModified(),
                                durationMs = meta.durationMs,
                                sizeBytes = if (sizeBytes > 0L) sizeBytes else cached.length(),
                                sampleRateHz = meta.sampleRateHz,
                                channels = meta.channels,
                                bitsPerSample = meta.bitsPerSample,
                                format = meta.format,
                                latitude = gps?.latitude,
                                longitude = gps?.longitude,
                                gpsAccuracyMeters = gps?.accuracyMeters,
                                contentUri = itemUri,
                                isSafDocument = false,
                                fileExtension = ext.ifEmpty { meta.format.extension }
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return results
    }

    private fun ensureLocalInspectFile(
        uri: Uri,
        displayNameWithExt: String,
        sizeBytes: Long,
        modifiedMs: Long
    ): File? {
        val safeName = displayNameWithExt.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val keyHash = abs(uri.toString().hashCode())
        val cacheName = "${keyHash}_${sizeBytes}_${modifiedMs}_$safeName"
        val cacheFile = File(inspectCacheDirectory(), cacheName)
        if (cacheFile.exists() && (sizeBytes <= 0L || cacheFile.length() == sizeBytes)) {
            return cacheFile
        }
        val tmpFile = File(inspectCacheDirectory(), "$cacheName.tmp")
        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                tmpFile.outputStream().use { out ->
                    input.copyTo(out)
                }
                true
            } ?: false
            if (!copied || !tmpFile.exists()) {
                runCatching { tmpFile.delete() }
                return null
            }
            if (cacheFile.exists()) {
                cacheFile.delete()
            }
            if (!tmpFile.renameTo(cacheFile)) {
                tmpFile.copyTo(cacheFile, overwrite = true)
                tmpFile.delete()
            }
            cacheFile
        } catch (_: Exception) {
            runCatching { tmpFile.delete() }
            null
        }
    }

    private fun pruneInspectCache(activeInspectFiles: Set<String>) {
        try {
            inspectCacheDirectory().listFiles()?.forEach { file ->
                if (file.isFile && file.absolutePath !in activeInspectFiles) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun renameRecording(recording: RecordingFile, newName: String): Boolean {
        val ext = recording.fileExtension.ifEmpty { recording.format.extension }
        val sanitized = RecordingsFolderNaming.sanitizeRecordingBaseName(newName)
        if (sanitized.isEmpty()) return false
        val newFullName = "$sanitized.$ext"
        val oldFullName = recording.fileNameWithExtension

        return withContext(Dispatchers.IO) {
            val uri = recording.contentUri
            val success = if (uri != null && recording.isSafDocument) {
                try {
                    DocumentsContract.renameDocument(context.contentResolver, uri, newFullName) != null
                } catch (_: Exception) {
                    false
                }
            } else if (uri != null) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, newFullName)
                    }
                    context.contentResolver.update(uri, values, null, null) > 0
                } catch (_: Exception) {
                    false
                }
            } else {
                val target = File(recording.file.parentFile, newFullName)
                if (target.exists() && target.absolutePath != recording.file.absolutePath) {
                    false
                } else {
                    recording.file.renameTo(target)
                }
            }

            if (success) {
                migrateGpsTagName(oldFullName, newFullName)
                refresh()
            }
            success
        }
    }

    suspend fun deleteRecording(recording: RecordingFile): Boolean {
        return withContext(Dispatchers.IO) {
            val fileName = recording.fileNameWithExtension
            val uri = recording.contentUri
            val deleted = if (uri != null && recording.isSafDocument) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                } catch (_: Exception) {
                    false
                }
            } else if (uri != null) {
                try {
                    context.contentResolver.delete(uri, null, null) > 0
                } catch (_: Exception) {
                    false
                }
            } else {
                recording.file.delete()
            }

            if (deleted) {
                if (uri != null && recording.file.parentFile?.absolutePath == inspectCacheDirectory().absolutePath) {
                    runCatching { recording.file.delete() }
                }
                synchronized(gpsLock) {
                    val root = readGpsIndexLocked()
                    if (root.has(fileName)) {
                        root.remove(fileName)
                        writeGpsIndexLocked(root)
                    }
                }
                refresh()
            }
            deleted
        }
    }

    suspend fun copyToUri(recording: RecordingFile, destinationUri: Uri): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val resolver = context.contentResolver
                val uri = recording.contentUri
                resolver.openOutputStream(destinationUri)?.use { out ->
                    val input = if (uri != null) {
                        resolver.openInputStream(uri)
                    } else {
                        recording.file.inputStream()
                    }
                    input?.use { stream ->
                        stream.copyTo(out)
                    } ?: return@withContext false
                } != null
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun defaultMediaRelativePath(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Environment.DIRECTORY_RECORDINGS}/${RecordingsFolderNaming.SUBFOLDER_NAME}"
        } else {
            "${Environment.DIRECTORY_MUSIC}/${RecordingsFolderNaming.SUBFOLDER_NAME}"
        }
    }

    private fun queryMediaStoreDisplayNames(relPath: String): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptySet()
        val names = HashSet<String>()
        val collections = listOf(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Files.getContentUri("external")
        )
        for (collection in collections) {
            try {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("$relPath%"),
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        val rowRel = if (relIdx >= 0) cursor.getString(relIdx) else ""
                        if (!rowRel.trimEnd('/').equals(relPath.trimEnd('/'), ignoreCase = true)) continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        if (!name.isNullOrBlank()) names.add(name.lowercase(Locale.US))
                    }
                }
            } catch (_: Exception) {
            }
        }
        return names
    }

    private fun queryMediaStoreDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun querySafChildNames(treeUri: Uri, treeDocId: String): Set<String> {
        val names = HashSet<String>()
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) names.add(name.lowercase(Locale.US))
                }
            }
        } catch (_: Exception) {
        }
        return names
    }

    private fun querySingleDocumentDisplayName(docUri: Uri): String? {
        return try {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pickUniqueFileName(
        desiredName: String,
        format: RecordingFileFormat,
        existingLowerNames: Set<String>
    ): String {
        val ext = desiredName.substringAfterLast('.', missingDelimiterValue = format.extension)
        val base = desiredName.substringBeforeLast('.', missingDelimiterValue = desiredName)
        var candidate = "$base.$ext"
        var index = 1
        while (candidate.lowercase(Locale.US) in existingLowerNames) {
            candidate = "${base}_$index.$ext"
            index++
        }
        return candidate
    }

    private fun uniqueLocalFile(dir: File, desiredName: String, format: RecordingFileFormat): File {
        val ext = desiredName.substringAfterLast('.', missingDelimiterValue = format.extension)
        val base = desiredName.substringBeforeLast('.', missingDelimiterValue = desiredName)
        var candidate = File(dir, "$base.$ext")
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$index.$ext")
            index++
        }
        return candidate
    }

    private fun readGpsIndexLocked(): JSONObject {
        val file = gpsIndexFile
        if (!file.exists()) return JSONObject()
        return try {
            val text = file.readText()
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun writeGpsIndexLocked(root: JSONObject) {
        try {
            gpsIndexFile.writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    private fun readGpsMapLocked(): Map<String, GpsCoordinate> {
        val root = readGpsIndexLocked()
        val result = HashMap<String, GpsCoordinate>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val obj = root.optJSONObject(name) ?: continue
            val lat = obj.optDouble("lat", Double.NaN)
            val lon = obj.optDouble("lon", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue
            val acc = if (obj.has("acc")) obj.optDouble("acc").toFloat() else null
            val ts = obj.optLong("ts", 0L)
            result[name] = GpsCoordinate(
                latitude = lat,
                longitude = lon,
                accuracyMeters = acc,
                capturedAtMs = ts
            )
        }
        return result
    }
}
