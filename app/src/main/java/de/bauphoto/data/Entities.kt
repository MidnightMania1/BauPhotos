package de.bauphoto.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** A construction site. [driveId]/[folderItemId] are null while [pendingCreate] (created offline). */
@Entity
data class Site(
    @PrimaryKey val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int,
    val address: String?,
    val createdBy: String,
    val createdAt: Long,
    val driveId: String?,
    val folderItemId: String?,
    val pendingCreate: Boolean,
    /** Last photo/video for this site (OneDrive folder change or local upload); 0 = never. Added in DB version 2. */
    @ColumnInfo(defaultValue = "0") val lastUsedAt: Long = 0,
)

enum class MediaType { PHOTO, VIDEO }

enum class MediaStatus { WAITING_FOR_SITE, QUEUED, UPLOADING, DONE, FAILED }

@Entity
data class MediaItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localPath: String,
    val type: MediaType,
    val capturedAt: Long,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Float?,
    val siteId: String?,
    val remoteName: String,
    val status: MediaStatus,
    val uploadUrl: String? = null,
    val uploadedBytes: Long = 0,
    val error: String? = null,
)
