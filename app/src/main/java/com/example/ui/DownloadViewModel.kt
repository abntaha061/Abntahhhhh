package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.DownloadItem
import com.example.data.DownloadRepository
import com.example.service.DownloadService
import com.example.utils.PlaylistVideo
import com.example.utils.StreamFormat
import com.example.utils.VideoMetadata
import com.example.utils.YoutubeExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "DownloadViewModel"
    private val repository: DownloadRepository
    
    // States
    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _videoMetadata = MutableStateFlow<VideoMetadata?>(null)
    val videoMetadata: StateFlow<VideoMetadata?> = _videoMetadata.asStateFlow()

    private val _playlistMetadata = MutableStateFlow<Pair<String, List<PlaylistVideo>>?>(null)
    val playlistMetadata: StateFlow<Pair<String, List<PlaylistVideo>>?> = _playlistMetadata.asStateFlow()

    private val _showFormatDialog = MutableStateFlow(false)
    val showFormatDialog: StateFlow<Boolean> = _showFormatDialog.asStateFlow()

    private val _showPlaylistDialog = MutableStateFlow(false)
    val showPlaylistDialog: StateFlow<Boolean> = _showPlaylistDialog.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = DownloadRepository(database.downloadDao())
    }

    // Reactive streams from database
    val downloadHistory: StateFlow<List<DownloadItem>> = repository.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onUrlChange(newUrl: String) {
        _urlInput.value = newUrl
        _errorMessage.value = null
    }

    fun clearInput() {
        _urlInput.value = ""
        _videoMetadata.value = null
        _playlistMetadata.value = null
        _errorMessage.value = null
    }

    fun processUrl() {
        val input = _urlInput.value.trim()
        if (input.isEmpty()) {
            _errorMessage.value = "الرجاء إدخال رابط يوتيوب صحيح"
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _videoMetadata.value = null
            _playlistMetadata.value = null

            try {
                val playlistId = YoutubeExtractor.extractPlaylistId(input)
                val videoId = YoutubeExtractor.extractVideoId(input)

                if (playlistId != null) {
                    // Extract Playlist
                    val result = withContext(Dispatchers.IO) {
                        YoutubeExtractor.fetchPlaylistVideos(playlistId)
                    }
                    if (result.second.isEmpty()) {
                        throw Exception("لم يتم العثور على فيديوهات في قائمة التشغيل أو الرابط غير مدعوم")
                    }
                    _playlistMetadata.value = result
                    _showPlaylistDialog.value = true
                } else if (videoId != null) {
                    // Extract Single Video
                    val metadata = withContext(Dispatchers.IO) {
                        YoutubeExtractor.fetchVideoMetadata(videoId)
                    }
                    if (metadata == null) {
                        throw Exception("تعذر استخراج بيانات الفيديو. يرجى التحقق من اتصالك بالإنترنت")
                    }
                    _videoMetadata.value = metadata
                    _showFormatDialog.value = true
                } else {
                    _errorMessage.value = "رابط غير مدعوم. تأكد من إدخال رابط فيديو أو قائمة تشغيل يوتيوب"
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error extraction", e)
                _errorMessage.value = e.message ?: "حدث خطأ غير متوقع أثناء استخراج الرابط"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun dismissFormatDialog() {
        _showFormatDialog.value = false
    }

    fun dismissPlaylistDialog() {
        _showPlaylistDialog.value = false
    }

    fun startSingleDownload(metadata: VideoMetadata, format: StreamFormat) {
        viewModelScope.launch {
            try {
                // Get standard target path for downloads
                val context = getApplication<Application>().applicationContext
                val downloadFolder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) 
                    ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                
                val safeTitle = metadata.title.replace("[\\\\/:*?\"<>|]".toRegex(), "_")
                val extension = format.container
                val file = File(downloadFolder, "$safeTitle.$extension")
                
                val downloadUrl = "https://www.youtube.com/watch?v=${metadata.videoId}&itag=${format.itag}&video_only=${format.isVideoOnly}&audio_only=${format.isAudioOnly}"
                val downloadItem = DownloadItem(
                    title = metadata.title,
                    videoId = metadata.videoId,
                    url = downloadUrl,
                    filePath = file.absolutePath,
                    fileSize = format.sizeBytes,
                    thumbnailUrl = metadata.thumbnailUrl,
                    formatQuality = format.qualityLabel
                )

                val id = repository.insertDownload(downloadItem).toInt()
                
                // Trigger Background Service
                val intent = Intent(context, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_START_DOWNLOAD
                    putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
                }
                context.startService(intent)
                
                _showFormatDialog.value = false
                clearInput()
            } catch (e: Exception) {
                Log.e(TAG, "Error starting download", e)
                _errorMessage.value = "فشل بدء التحميل: ${e.localizedMessage}"
            }
        }
    }

    fun startPlaylistDownloads(playlistTitle: String, videos: List<PlaylistVideo>) {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>().applicationContext
                _showPlaylistDialog.value = false
                clearInput()

                // Trigger downloads for each video in the playlist sequentially
                videos.forEach { video ->
                    // For playlists, we extract each video metadata in the background and download it automatically 
                    // in high merged quality (like 720p or highest available format)
                    launch(Dispatchers.IO) {
                        try {
                            val metadata = YoutubeExtractor.fetchVideoMetadata(video.videoId) ?: return@launch
                            // Find highest merged format (not audio only, not video only)
                            val bestMergedFormat = metadata.formats.firstOrNull { !it.isAudioOnly && !it.isVideoOnly }
                                ?: metadata.formats.firstOrNull { !it.isAudioOnly } // fallback to any
                                ?: metadata.formats.firstOrNull() // ultimate fallback
                            
                            if (bestMergedFormat != null) {
                                withContext(Dispatchers.Main) {
                                    startSingleDownloadForPlaylist(metadata, bestMergedFormat, playlistTitle)
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to download playlist video ${video.videoId}", e)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error downloading playlist", e)
            }
        }
    }

    private suspend fun startSingleDownloadForPlaylist(metadata: VideoMetadata, format: StreamFormat, playlistName: String) {
        val context = getApplication<Application>().applicationContext
        val downloadFolder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        
        val safeTitle = metadata.title.replace("[\\\\/:*?\"<>|]".toRegex(), "_")
        val file = File(downloadFolder, "$safeTitle.${format.container}")
        
        val downloadUrl = "https://www.youtube.com/watch?v=${metadata.videoId}&itag=${format.itag}&video_only=${format.isVideoOnly}&audio_only=${format.isAudioOnly}"
        val downloadItem = DownloadItem(
            title = metadata.title,
            videoId = metadata.videoId,
            url = downloadUrl,
            filePath = file.absolutePath,
            fileSize = format.sizeBytes,
            thumbnailUrl = metadata.thumbnailUrl,
            formatQuality = format.qualityLabel,
            isPlaylist = true,
            playlistTitle = playlistName
        )

        val id = repository.insertDownload(downloadItem).toInt()
        
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_START_DOWNLOAD
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
        }
        context.startService(intent)
    }

    fun pauseDownload(id: Int) {
        val context = getApplication<Application>().applicationContext
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_PAUSE_DOWNLOAD
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
        }
        context.startService(intent)
    }

    fun resumeDownload(id: Int) {
        val context = getApplication<Application>().applicationContext
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_RESUME_DOWNLOAD
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
        }
        context.startService(intent)
    }

    fun cancelDownload(id: Int) {
        val context = getApplication<Application>().applicationContext
        val intent = Intent(context, DownloadService::class.java).apply {
            action = DownloadService.ACTION_CANCEL_DOWNLOAD
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, id)
        }
        context.startService(intent)
    }

    fun deleteHistoryItem(item: DownloadItem) {
        viewModelScope.launch {
            repository.deleteDownload(item)
            // Delete file too
            val file = File(item.filePath)
            if (file.exists()) {
                file.delete()
            }
        }
    }
}
