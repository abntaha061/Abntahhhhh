package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.AppDatabase
import com.example.data.DownloadItem
import com.example.data.DownloadRepository
import com.example.utils.YoutubeExtractor
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.DownloadProgressCallback
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DownloadService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    
    private lateinit var repository: DownloadRepository
    private val activeDownloadJobs = ConcurrentHashMap<Int, kotlinx.coroutines.Job>()
    
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val TAG = "DownloadService"
        private const val CHANNEL_ID = "download_channel"
        private const val NOTIFICATION_ID = 1001
        
        const val ACTION_START_DOWNLOAD = "com.example.downloader.START"
        const val ACTION_PAUSE_DOWNLOAD = "com.example.downloader.PAUSE"
        const val ACTION_RESUME_DOWNLOAD = "com.example.downloader.RESUME"
        const val ACTION_CANCEL_DOWNLOAD = "com.example.downloader.CANCEL"
        
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }

    override fun onCreate() {
        super.onCreate()
        val database = AppDatabase.getDatabase(this)
        repository = DownloadRepository(database.downloadDao())
        createNotificationChannel()
        
        try {
            YoutubeDL.getInstance().init(application)
            FFmpeg.getInstance().init(application)
            Log.d(TAG, "YoutubeDL and FFmpeg initialized successfully")
            
            // Background update to latest yt-dlp
            serviceScope.launch(Dispatchers.IO) {
                try {
                    val status = YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                    Log.d(TAG, "YoutubeDL updated successfully. Status: $status")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to update YoutubeDL dynamically", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize YoutubeDL / FFmpeg", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val downloadId = intent?.getIntExtra(EXTRA_DOWNLOAD_ID, -1) ?: -1
        
        if (downloadId != -1) {
            when (action) {
                ACTION_START_DOWNLOAD -> {
                    startForeground(NOTIFICATION_ID, createNotification("جاري التحضير...", 0))
                    startDownload(downloadId)
                }
                ACTION_PAUSE_DOWNLOAD -> pauseDownload(downloadId)
                ACTION_RESUME_DOWNLOAD -> startDownload(downloadId)
                ACTION_CANCEL_DOWNLOAD -> cancelDownload(downloadId)
            }
        }
        
        return START_NOT_STICKY
    }

    private fun startDownload(downloadId: Int) {
        if (activeDownloadJobs.containsKey(downloadId)) return
        
        val job = serviceScope.launch {
            val downloadItem = repository.getDownloadById(downloadId) ?: return@launch
            
            // Set status to DOWNLOADING
            val activeItem = downloadItem.copy(status = "DOWNLOADING")
            repository.updateDownload(activeItem)
            
            try {
                // Perform download with resume support (Range Header)
                downloadFileResilient(activeItem)
            } catch (e: Exception) {
                Log.e(TAG, "Download failed for item $downloadId", e)
                val failedItem = repository.getDownloadById(downloadId) ?: downloadItem
                repository.updateDownload(
                    failedItem.copy(
                        status = "FAILED",
                        downloadSpeed = "",
                        eta = "فشل التحميل"
                    )
                )
                updateNotification("فشل تحميل: ${downloadItem.title}", 0, true)
            } finally {
                activeDownloadJobs.remove(downloadId)
                checkStopForeground()
            }
        }
        
        activeDownloadJobs[downloadId] = job
    }

    private fun pauseDownload(downloadId: Int) {
        val job = activeDownloadJobs.remove(downloadId)
        job?.cancel()
        try {
            YoutubeDL.getInstance().destroyProcessById(downloadId.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying process $downloadId", e)
        }
        
        serviceScope.launch {
            val item = repository.getDownloadById(downloadId) ?: return@launch
            repository.updateDownload(
                item.copy(
                    status = "PAUSED",
                    downloadSpeed = "",
                    eta = "مؤقت"
                )
            )
            updateNotification("تم إيقاف التحميل مؤقتاً: ${item.title}", item.progress)
        }
    }

    private fun cancelDownload(downloadId: Int) {
        val job = activeDownloadJobs.remove(downloadId)
        job?.cancel()
        try {
            YoutubeDL.getInstance().destroyProcessById(downloadId.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying process $downloadId", e)
        }
        
        serviceScope.launch {
            val item = repository.getDownloadById(downloadId) ?: return@launch
            // Delete file if exists
            val file = File(item.filePath)
            if (file.exists()) {
                file.delete()
            }
            repository.deleteDownload(item)
            updateNotification("تم إلغاء تحميل: ${item.title}", 0, true)
            checkStopForeground()
        }
    }

    private fun parseSpeed(line: String): String? {
        if (line.contains("at ")) {
            val part = line.substringAfter("at ").trim().substringBefore(" ")
            if (part.isNotEmpty() && (part.contains("/s") || part.contains("B/s"))) {
                return part.replace("KiB/s", "كيلو/ثانية")
                    .replace("MiB/s", "ميجا/ثانية")
                    .replace("GiB/s", "جيجا/ثانية")
                    .replace("B/s", "بايت/ثانية")
            }
        }
        return null
    }

    private suspend fun downloadUsingYoutubeDL(item: DownloadItem) {
        val uri = android.net.Uri.parse(item.url)
        val videoId = uri.getQueryParameter("v") ?: item.videoId
        val itag = uri.getQueryParameter("itag")
        val videoOnly = uri.getQueryParameter("video_only")?.toBoolean() ?: false
        val audioOnly = uri.getQueryParameter("audio_only")?.toBoolean() ?: false
        
        val cleanYoutubeUrl = "https://www.youtube.com/watch?v=$videoId"
        val outputFile = File(item.filePath)
        outputFile.parentFile?.mkdirs()
        
        if (outputFile.exists() && item.progress == 100) {
            return
        }
        
        val request = YoutubeDLRequest(cleanYoutubeUrl)
        request.addOption("--no-mtime")
        
        if (!itag.isNullOrEmpty()) {
            if (videoOnly) {
                request.addOption("-f", "$itag+bestaudio/best")
                request.addOption("--merge-output-format", "mp4")
            } else if (audioOnly) {
                request.addOption("-f", "$itag")
            } else {
                request.addOption("-f", "$itag")
            }
        } else {
            request.addOption("-f", "bestvideo+bestaudio/best")
            request.addOption("--merge-output-format", "mp4")
        }
        
        request.addOption("-o", outputFile.absolutePath)
        
        var lastUpdateTime = System.currentTimeMillis()
        
        val callback = DownloadProgressCallback { progress, etaInSeconds, line ->
            val now = System.currentTimeMillis()
            if (now - lastUpdateTime >= 1000 || progress >= 100f) {
                lastUpdateTime = now
                val progressPercent = progress.toInt().coerceIn(0, 100)
                val speed = parseSpeed(line) ?: ""
                val etaStr = if (progressPercent < 100) formatEta(etaInSeconds) else "اكتمل"
                
                serviceScope.launch {
                    val itemToUpdate = repository.getDownloadById(item.id) ?: item
                    repository.updateDownload(
                        itemToUpdate.copy(
                            progress = progressPercent,
                            status = if (progressPercent >= 100) "COMPLETED" else "DOWNLOADING",
                            downloadSpeed = if (progressPercent >= 100) "" else speed,
                            eta = etaStr
                        )
                    )
                    
                    if (progressPercent >= 100) {
                        updateNotification("اكتمل تحميل: ${item.title}", 100)
                    } else {
                        updateNotification("جاري تحميل: ${item.title}", progressPercent)
                    }
                }
            }
        }
        
        withContext(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().execute(request, item.id.toString(), callback)
            } catch (e: Exception) {
                val currentJob = activeDownloadJobs[item.id]
                if (currentJob == null || currentJob.isCancelled) {
                    Log.d(TAG, "Download job for ${item.id} was cancelled/paused.")
                    return@withContext
                }
                throw e
            }
        }
    }

    private suspend fun downloadFileResilient(item: DownloadItem) {
        if (item.url.contains("youtube.com") || item.url.contains("youtu.be")) {
            try {
                downloadUsingYoutubeDL(item)
                return
            } catch (e: Exception) {
                Log.e(TAG, "YoutubeDL download failed", e)
                throw e
            }
        }

        val file = File(item.filePath)
        
        // Ensure parent directory exists
        file.parentFile?.mkdirs()
        
        var downloadedBytes = 0L
        if (file.exists()) {
            downloadedBytes = file.length()
        }
        
        // Check if we need to start from scratch or append
        val isResume = downloadedBytes > 0 && item.status == "PAUSED"
        
        val requestBuilder = Request.Builder()
            .url(item.url)
            .addHeader("User-Agent", "Mozilla/5.0")
            
        if (downloadedBytes > 0) {
            requestBuilder.addHeader("Range", "bytes=$downloadedBytes-")
        }
        
        val request = requestBuilder.build()
        
        var retryCount = 0
        val maxRetries = 5
        var success = false
        
        while (retryCount < maxRetries && !success) {
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    
                    if (code != 200 && code != 206) {
                        throw Exception("Server returned HTTP $code")
                    }
                    
                    val body = response.body ?: throw Exception("Empty response body")
                    val responseLength = body.contentLength()
                    
                    val totalBytes = if (code == 206) {
                        downloadedBytes + responseLength
                    } else {
                        responseLength
                    }
                    
                    // Update file size in DB if needed
                    val updatedItem = repository.getDownloadById(item.id) ?: item
                    repository.updateDownload(updatedItem.copy(fileSize = totalBytes))
                    
                    val inputStream = body.byteStream()
                    val outputStream = RandomAccessFile(file, "rw")
                    
                    if (code == 206) {
                        outputStream.seek(downloadedBytes)
                    } else {
                        outputStream.setLength(0)
                        downloadedBytes = 0
                    }
                    
                    val buffer = ByteArray(16384) // 16KB buffer
                    var bytesRead: Int
                    var lastUpdateTime = System.currentTimeMillis()
                    var lastUpdatedBytes = downloadedBytes
                    
                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        // Check if job was cancelled
                        val currentJob = activeDownloadJobs[item.id]
                        if (currentJob == null || currentJob.isCancelled) {
                            inputStream.close()
                            outputStream.close()
                            return
                        }
                        
                        outputStream.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead
                        
                        val now = System.currentTimeMillis()
                        if (now - lastUpdateTime >= 1000) { // Update database every 1 second
                            val progress = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt() else 0
                            
                            // Speed Calculation
                            val timeDiffSec = (now - lastUpdateTime) / 1000.0
                            val bytesDiff = downloadedBytes - lastUpdatedBytes
                            val speedBytesPerSec = if (timeDiffSec > 0) (bytesDiff / timeDiffSec).toLong() else 0L
                            val speedString = formatSpeed(speedBytesPerSec)
                            
                            // ETA Calculation
                            val remainingBytes = totalBytes - downloadedBytes
                            val etaSec = if (speedBytesPerSec > 0) remainingBytes / speedBytesPerSec else 0L
                            val etaString = formatEta(etaSec)
                            
                            val itemToUpdate = repository.getDownloadById(item.id) ?: item
                            repository.updateDownload(
                                itemToUpdate.copy(
                                    downloadedSize = downloadedBytes,
                                    progress = progress,
                                    status = "DOWNLOADING",
                                    downloadSpeed = speedString,
                                    eta = etaString
                                )
                            )
                            
                            updateNotification("جاري تحميل: ${item.title}", progress)
                            
                            lastUpdateTime = now
                            lastUpdatedBytes = downloadedBytes
                        }
                    }
                    
                    outputStream.close()
                    inputStream.close()
                    
                    // Final Successful Save
                    val completedItem = repository.getDownloadById(item.id) ?: item
                    repository.updateDownload(
                        completedItem.copy(
                            downloadedSize = totalBytes,
                            progress = 100,
                            status = "COMPLETED",
                            downloadSpeed = "",
                            eta = "اكتمل"
                        )
                    )
                    
                    updateNotification("اكتمل تحميل: ${item.title}", 100)
                    success = true
                }
            } catch (e: Exception) {
                retryCount++
                Log.e(TAG, "Download error, retry $retryCount / $maxRetries", e)
                if (retryCount >= maxRetries) {
                    throw e
                }
                // Wait 2 seconds before retry
                Thread.sleep(2000)
            }
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        val kb = bytesPerSec / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format("%.1f ميجا/ثانية", mb)
            else -> String.format("%.1f كيلو/ثانية", kb)
        }
    }

    private fun formatEta(seconds: Long): String {
        if (seconds <= 0) return "--:--"
        val min = seconds / 60
        val sec = seconds % 60
        return String.format("%02d:%02d متبقي", min, sec)
    }

    private fun checkStopForeground() {
        if (activeDownloadJobs.isEmpty()) {
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "تحميل الفيديوهات في الخلفية",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(contentText: String, progress: Int): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = android.app.PendingIntent.getActivity(
            this,
            0,
            intent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("منزل اليوتيوب السريع")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(pendingIntent)
            .setProgress(100, progress, progress == 0)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(contentText: String, progress: Int, isSilent: Boolean = false) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!isSilent) {
            notificationManager.notify(NOTIFICATION_ID, createNotification(contentText, progress))
        } else {
            notificationManager.cancel(NOTIFICATION_ID)
        }
    }

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
