package com.example.data

import kotlinx.coroutines.flow.Flow

class DownloadRepository(private val downloadDao: DownloadDao) {
    val allDownloads: Flow<List<DownloadItem>> = downloadDao.getAllDownloads()

    suspend fun getDownloadById(id: Int): DownloadItem? = downloadDao.getDownloadById(id)

    suspend fun getDownloadByVideoId(videoId: String): DownloadItem? = downloadDao.getDownloadByVideoId(videoId)

    suspend fun getActiveDownloads(): List<DownloadItem> = downloadDao.getActiveDownloads()

    suspend fun insertDownload(item: DownloadItem): Long = downloadDao.insertDownload(item)

    suspend fun updateDownload(item: DownloadItem) = downloadDao.updateDownload(item)

    suspend fun deleteDownload(item: DownloadItem) = downloadDao.deleteDownload(item)

    suspend fun deleteDownloadById(id: Int) = downloadDao.deleteDownloadById(id)
}
