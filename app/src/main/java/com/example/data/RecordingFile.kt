package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.audio.GpsCoordinate
import com.example.audio.ParsedAudioMetadata
import com.example.audio.RecordingFileFormat
import com.example.audio.RecordingProvenance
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
    val fileExtension: String = file.extension.ifEmpty { format.extension },
    val createdByPocketBioacoustics: Boolean = false,
    val relativeSubfolder: String? = null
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

object AudioMediaPermissionHelper {
    fun requiredPermission(sdkInt: Int = Build.VERSION.SDK_INT): String? {
        return when {
            sdkInt >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.READ_MEDIA_AUDIO
            sdkInt >= Build.VERSION_CODES.M -> Manifest.permission.READ_EXTERNAL_STORAGE
            else -> null
        }
    }

    fun hasAudioReadPermission(context: Context): Boolean {
        val permission = requiredPermission() ?: return true
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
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

    fun isPocketBioacousticsPath(pathOrLabel: String?): Boolean {
        if (pathOrLabel.isNullOrBlank()) return false
        return pathOrLabel.split('/', '\\', ':')
            .any { segment ->
                segment.equals(SUBFOLDER_NAME, ignoreCase = true) ||
                    segment.equals("WaveLoop", ignoreCase = true)
            }
    }

    fun isCreatedByPocketBioacoustics(
        meta: ParsedAudioMetadata,
        baseName: String,
        folderOrRelativePath: String?
    ): Boolean {
        return meta.createdByApp ||
            RecordingProvenance.isLegacyTimestampFileName(baseName) ||
            isPocketBioacousticsPath(folderOrRelativePath)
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
