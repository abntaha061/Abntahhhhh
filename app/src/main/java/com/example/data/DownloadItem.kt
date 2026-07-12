package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_items")
data class DownloadItem(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val videoId: String,
    val url: String,
    val filePath: String,
    val fileSize: Long,
    val downloadedSize: Long = 0,
    val progress: Int = 0,
    val status: String = "PENDING", // PENDING, DOWNLOADING, COMPLETED, FAILED, PAUSED
    val downloadSpeed: String = "",
    val eta: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val thumbnailUrl: String = "",
    val formatQuality: String = "",
    val isPlaylist: Boolean = false,
    val playlistTitle: String? = null
)
