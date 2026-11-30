package com.example.data

import android.net.Uri
import android.os.Build
import com.example.audio.GpsCoordinate
import com.example.audio.RecordingFileFormat
import java.io.File

data class RecordingFile(
    val path: String,
    val file: File,
    val displayName: String,
    val createdAtMs: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val format: RecordingFileFormat = RecordingFileFormat.WAV,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val contentUri: Uri? = null,
    val isSafDocument: Boolean = false,
    val fileExtension: String = file.extension.ifEmpty { format.extension }
) {
    val fileNameWithExtension: String
        get() = "$displayName.${fileExtension.ifEmpty { format.extension }}"

    val gpsCoordinate: GpsCoordinate?
        get() = if (latitude != null && longitude != null) {
            GpsCoordinate(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = gpsAccuracyMeters
            )
        } else {
            null
        }
}

object RecordingsFolderNaming {
    const val SUBFOLDER_NAME = "PocketBioacoustics"
    const val DEFAULT_DISPLAY_PATH_API31 = "Recordings/$SUBFOLDER_NAME/"
    const val DEFAULT_DISPLAY_PATH_API29 = "Music/$SUBFOLDER_NAME/"
    const val DEFAULT_DISPLAY_PATH_LEGACY = "$SUBFOLDER_NAME/"

    fun defaultDisplayFolder(sdkInt: Int = Build.VERSION.SDK_INT): String {
        return when {
            sdkInt >= Build.VERSION_CODES.S -> DEFAULT_DISPLAY_PATH_API31
            sdkInt >= Build.VERSION_CODES.Q -> DEFAULT_DISPLAY_PATH_API29
            else -> DEFAULT_DISPLAY_PATH_LEGACY
        }
    }

    fun formatDisplayPath(
        customTreeUri: String?,
        customLabel: String?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): String {
        if (customTreeUri.isNullOrBlank()) {
            return defaultDisplayFolder(sdkInt)
        }
        val clean = customLabel?.trim()?.trimEnd('/')
        if (!clean.isNullOrEmpty()) {
            return "$clean/"
        }
        return extractTreeFolderLabel(customTreeUri)
    }

    fun extractTreeFolderLabel(treeUriString: String): String {
        val decoded = runCatching {
            java.net.URLDecoder.decode(treeUriString, "UTF-8")
        }.getOrDefault(treeUriString)
        val treeSegment = decoded.substringAfter("/tree/", missingDelimiterValue = decoded)
            .substringBefore("/document/")
        val colonIndex = treeSegment.indexOf(':')
        if (colonIndex >= 0) {
            val volume = treeSegment.substring(0, colonIndex)
            val relPath = treeSegment.substring(colonIndex + 1).trim('/').trim()
            return when {
                relPath.isNotEmpty() && volume.equals("primary", ignoreCase = true) -> "$relPath/"
                relPath.isNotEmpty() -> "$volume: $relPath/"
                volume.equals("primary", ignoreCase = true) -> "Internal Storage/"
                else -> "$volume/"
            }
        }
        val fallback = treeSegment.substringAfterLast('/').trim('/').trim()
        return if (fallback.isNotEmpty()) "$fallback/" else "Custom Folder/"
    }

    fun sanitizeRecordingBaseName(rawName: String): String {
        return rawName
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\.(wav|flac|m4a|aiff|aif)$", RegexOption.IGNORE_CASE), "")
            .trim()
    }
}
