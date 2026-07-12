package com.example.utils

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

data class VideoMetadata(
    val videoId: String,
    val title: String,
    val author: String,
    val durationSeconds: Long,
    val thumbnailUrl: String,
    val formats: List<StreamFormat>,
    val subtitles: List<SubtitleTrack> = emptyList()
)

data class StreamFormat(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val qualityLabel: String, // e.g. "1080p", "720p", "128kbps"
    val isAudioOnly: Boolean,
    val isVideoOnly: Boolean,
    val container: String, // mp4, webm, m4a, etc.
    val sizeBytes: Long,
    val sizeString: String, // e.g. "15.4 MB"
    val fps: Int = 0,
    val bitrate: Long = 0
)

data class SubtitleTrack(
    val languageCode: String,
    val languageName: String,
    val baseUrl: String
)

object YoutubeExtractor {
    private const val TAG = "YoutubeExtractor"
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun extractVideoId(url: String): String? {
        val cleanUrl = url.trim()
        val regex = "^(?:https?:\\/\\/)?(?:www\\.)?(?:youtube\\.com\\/(?:watch\\?(?:.*&)?v=|embed\\/|v\\/)|youtu\\.be\\/)([a-zA-Z0-9_-]{11})".toRegex()
        val matchResult = regex.find(cleanUrl)
        if (matchResult != null) return matchResult.groups[1]?.value
        
        // Fallback for short links or query parameters
        if (cleanUrl.contains("v=")) {
            return cleanUrl.substringAfter("v=").substringBefore("&")
        }
        if (cleanUrl.contains("youtu.be/")) {
            return cleanUrl.substringAfter("youtu.be/").substringBefore("?").substringBefore("/")
        }
        if (cleanUrl.length == 11) {
            return cleanUrl // Directly passed video ID
        }
        return null
    }

    fun extractPlaylistId(url: String): String? {
        val cleanUrl = url.trim()
        if (cleanUrl.contains("list=")) {
            return cleanUrl.substringAfter("list=").substringBefore("&")
        }
        return null
    }

    @Throws(IOException::class)
    fun fetchVideoMetadata(videoId: String): VideoMetadata? {
        val url = "https://www.youtube.com/youtubei/v1/player"
        val mediaType = "application/json; charset=utf-8".toMediaType()
        
        val clients = listOf(
            Pair("ANDROID_TESTSUITE", "1.9"),
            Pair("TVHTML5", "7.20190912.01.00"),
            Pair("ANDROID", "17.31.35"),
            Pair("WEB_EMBEDDED_PLAYER", "1.20210621.02.00"),
            Pair("WEB", "2.20210621.02.00")
        )

        var lastErrorReason = "تعذر الحصول على معلومات الفيديو من يوتيوب"
        
        for ((clientName, clientVersion) in clients) {
            try {
                val payload = """
                    {
                        "videoId": "$videoId",
                        "context": {
                            "client": {
                                "clientName": "$clientName",
                                "clientVersion": "$clientVersion",
                                "hl": "ar",
                                "gl": "EG",
                                "utcOffsetMinutes": 120
                            }
                        }
                    }
                """.trimIndent()

                val request = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(mediaType))
                    .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Mobile Safari/537.36")
                    .addHeader("Content-Type", "application/json")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Client $clientName failed with response code: ${response.code}")
                        return@use
                    }
                    
                    val responseBody = response.body?.string() ?: return@use
                    val json = JSONObject(responseBody)
                    
                    val playabilityStatus = json.optJSONObject("playabilityStatus")
                    val status = playabilityStatus?.optString("status") ?: "OK"
                    if (status == "ERROR" || status == "UNPLAYABLE") {
                        val reason = playabilityStatus?.optString("reason") ?: "Unknown error"
                        lastErrorReason = reason
                        Log.w(TAG, "Client $clientName returned status $status. Reason: $reason")
                        return@use
                    }

                    val videoDetails = json.optJSONObject("videoDetails") ?: return@use
                    val streamingData = json.optJSONObject("streamingData") ?: return@use
                    
                    val title = videoDetails.optString("title") ?: "Unknown Title"
                    val author = videoDetails.optString("author") ?: "Unknown Author"
                    val lengthSeconds = videoDetails.optLong("lengthSeconds", 0L)
                    
                    // Thumbnail extraction
                    val thumbnailObj = videoDetails.optJSONObject("thumbnail")
                    val thumbnailsArray = thumbnailObj?.optJSONArray("thumbnails")
                    var thumbnailUrl = "https://img.youtube.com/vi/$videoId/hqdefault.jpg" // default fallback
                    if (thumbnailsArray != null && thumbnailsArray.length() > 0) {
                        // Get the last one (highest resolution)
                        val lastThumb = thumbnailsArray.optJSONObject(thumbnailsArray.length() - 1)
                        thumbnailUrl = lastThumb?.optString("url") ?: thumbnailUrl
                    }

                    val formats = ArrayList<StreamFormat>()
                    
                    // Parse progressive formats (video + audio merged, e.g. 720p, 360p)
                    val formatsArray = streamingData.optJSONArray("formats")
                    if (formatsArray != null) {
                        for (i in 0 until formatsArray.length()) {
                            val formatJson = formatsArray.optJSONObject(i) ?: continue
                            parseFormat(formatJson, lengthSeconds)?.let { formats.add(it) }
                        }
                    }
                    
                    // Parse adaptive formats (separate video or audio, e.g. 1080p, 1440p, audio m4a)
                    val adaptiveArray = streamingData.optJSONArray("adaptiveFormats")
                    if (adaptiveArray != null) {
                        for (i in 0 until adaptiveArray.length()) {
                            val formatJson = adaptiveArray.optJSONObject(i) ?: continue
                            parseFormat(formatJson, lengthSeconds)?.let { formats.add(it) }
                        }
                    }

                    // Subtitles (Captions) extraction
                    val subtitles = ArrayList<SubtitleTrack>()
                    val captions = json.optJSONObject("captions")
                    val playerCaptionsTracklistRenderer = captions?.optJSONObject("playerCaptionsTracklistRenderer")
                    val captionTracks = playerCaptionsTracklistRenderer?.optJSONArray("captionTracks")
                    if (captionTracks != null) {
                        for (i in 0 until captionTracks.length()) {
                            val track = captionTracks.optJSONObject(i) ?: continue
                            val languageCode = track.optString("languageCode") ?: continue
                            val languageName = track.optJSONObject("name")?.optString("simpleText") ?: languageCode
                            val baseUrl = track.optString("baseUrl") ?: continue
                            subtitles.add(SubtitleTrack(languageCode, languageName, baseUrl))
                        }
                    }

                    // Sort formats: Higher resolution/bitrate first
                    val sortedFormats = formats.sortedWith(
                        compareByDescending<StreamFormat> { !it.isAudioOnly }
                            .thenByDescending { getQualityScore(it.qualityLabel) }
                            .thenByDescending { it.bitrate }
                    )

                    // If we successfully parsed formats, we return the VideoMetadata!
                    if (sortedFormats.isNotEmpty() || lengthSeconds > 0) {
                        Log.i(TAG, "Successfully extracted metadata using client: $clientName")
                        return VideoMetadata(
                            videoId = videoId,
                            title = title,
                            author = author,
                            durationSeconds = lengthSeconds,
                            thumbnailUrl = thumbnailUrl,
                            formats = sortedFormats,
                            subtitles = subtitles
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error executing request with client $clientName", e)
                lastErrorReason = e.message ?: "Unknown request error"
            }
        }
        
        throw IOException("YouTube Blocked: $lastErrorReason")
    }

    private fun parseFormat(json: JSONObject, durationSeconds: Long): StreamFormat? {
        val itag = json.optInt("itag")
        var url = json.optString("url")
        
        // Handle ciphered URLs if any (rare with ANDROID_TESTSUITE)
        if (url.isNullOrEmpty()) {
            val signatureCipher = json.optString("signatureCipher") ?: json.optString("cipher")
            if (!signatureCipher.isNullOrEmpty()) {
                // If it is ciphered, parse details. Decrypting signature requires running js player,
                // but since ANDROID_TESTSUITE/TVHTML5 clients return direct URLs, we filter them.
                url = parseSignatureCipher(signatureCipher) ?: ""
            }
        }
        
        if (url.isEmpty()) return null

        val mimeType = json.optString("mimeType") ?: ""
        val qualityLabel = json.optString("qualityLabel") ?: json.optString("quality") ?: ""
        
        val isAudioOnly = mimeType.contains("audio")
        val isVideoOnly = mimeType.contains("video") && !mimeType.contains("codecs=\"") || 
                (mimeType.contains("video") && !mimeType.contains("mp4a") && !mimeType.contains("opus") && !mimeType.contains("aac") && !mimeType.contains("audio"))
        
        val container = when {
            mimeType.contains("mp4") -> "mp4"
            mimeType.contains("webm") -> "webm"
            mimeType.contains("ogg") -> "ogg"
            mimeType.contains("3gpp") -> "3gp"
            isAudioOnly -> "m4a"
            else -> "mp4"
        }

        val bitrate = json.optLong("bitrate", 0L)
        val fps = json.optInt("fps", 0)
        
        var sizeBytes = json.optLong("contentLength", 0L)
        if (sizeBytes == 0L && bitrate > 0 && durationSeconds > 0) {
            // Approximate size = bitrate (bps) * duration (sec) / 8
            sizeBytes = (bitrate * durationSeconds) / 8
        }

        val sizeString = formatSize(sizeBytes)
        
        val label = if (isAudioOnly) {
            val kbps = bitrate / 1000
            "${kbps}kbps " + (if (mimeType.contains("mp4a")) "M4A" else "WebM")
        } else {
            qualityLabel + (if (fps > 30) "p$fps" else "") + (if (isVideoOnly) " (فيديو فقط)" else " (فيديو + صوت)")
        }

        return StreamFormat(
            itag = itag,
            url = url,
            mimeType = mimeType,
            qualityLabel = label,
            isAudioOnly = isAudioOnly,
            isVideoOnly = isVideoOnly,
            container = container,
            sizeBytes = sizeBytes,
            sizeString = sizeString,
            fps = fps,
            bitrate = bitrate
        )
    }

    private fun parseSignatureCipher(cipher: String): String? {
        try {
            val params = cipher.split("&")
            var url: String? = null
            var s: String? = null
            var sp: String? = "sig"
            
            for (param in params) {
                val key = param.substringBefore("=")
                val value = URLDecoder.decode(param.substringAfter("="), "UTF-8")
                when (key) {
                    "url" -> url = value
                    "s" -> s = value
                    "sp" -> sp = value
                }
            }
            
            if (url != null && s != null) {
                // Return URL with signature (without full decipher algorithm, it might fail for signed videos,
                // which is why ANDROID_TESTSUITE is used as it avoids ciphering entirely!)
                return "$url&$sp=$s"
            }
            return url
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing signature cipher", e)
        }
        return null
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "مجهول الحجم"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format("%.2f جيجابايت", gb)
            mb >= 1.0 -> String.format("%.2f ميجابايت", mb)
            else -> String.format("%.2f كيلوبايت", kb)
        }
    }

    private fun getQualityScore(quality: String): Int {
        return when {
            quality.contains("4320p") || quality.contains("8K") -> 4320
            quality.contains("2160p") || quality.contains("4K") -> 2160
            quality.contains("1440p") || quality.contains("2K") -> 1440
            quality.contains("1080p") -> 1080
            quality.contains("720p") -> 720
            quality.contains("480p") -> 480
            quality.contains("360p") -> 360
            quality.contains("240p") -> 240
            quality.contains("144p") -> 144
            else -> 0
        }
    }

    // Playlist Extractor
    @Throws(IOException::class)
    fun fetchPlaylistVideos(playlistId: String): Pair<String, List<PlaylistVideo>> {
        val url = "https://www.youtube.com/youtubei/v1/browse"
        val mediaType = "application/json; charset=utf-8".toMediaType()
        
        val payload = """
            {
                "browseId": "VL$playlistId",
                "context": {
                    "client": {
                        "clientName": "WEB",
                        "clientVersion": "2.20210621.02.00",
                        "hl": "ar",
                        "gl": "EG"
                    }
                }
            }
        """.trimIndent()

        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(mediaType))
            .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Failed to fetch playlist info: $response")
            
            val responseBody = response.body?.string() ?: return "قائمة تشغيل مجهولة" to emptyList()
            val json = JSONObject(responseBody)
            
            // Extract Playlist Title
            var title = "قائمة تشغيل يوتيوب"
            try {
                val header = json.optJSONObject("header")
                val playlistHeaderRenderer = header?.optJSONObject("playlistHeaderRenderer")
                title = playlistHeaderRenderer?.optJSONObject("title")?.optString("simpleText") ?: title
            } catch (e: Exception) {
                // Ignore
            }

            val videos = ArrayList<PlaylistVideo>()
            
            // Recursive finder to extract video list from complex InnerTube browse json
            findVideoRenderers(json, videos)
            
            return title to videos
        }
    }

    private fun findVideoRenderers(json: Any, videos: ArrayList<PlaylistVideo>) {
        when (json) {
            is JSONObject -> {
                if (json.has("playlistVideoRenderer")) {
                    val renderer = json.getJSONObject("playlistVideoRenderer")
                    val videoId = renderer.optString("videoId")
                    if (!videoId.isNullOrEmpty()) {
                        val titleObj = renderer.optJSONObject("title")
                        val runs = titleObj?.optJSONArray("runs")
                        val videoTitle = if (runs != null && runs.length() > 0) {
                            runs.optJSONObject(0)?.optString("text") ?: "فيديو يوتيوب"
                        } else {
                            renderer.optString("title") ?: "فيديو يوتيوب"
                        }
                        
                        val lengthSeconds = renderer.optLong("lengthSeconds", 0L)
                        val uploaderObj = renderer.optJSONObject("shortBylineText")
                        val uploaderRuns = uploaderObj?.optJSONArray("runs")
                        val uploader = if (uploaderRuns != null && uploaderRuns.length() > 0) {
                            uploaderRuns.optJSONObject(0)?.optString("text") ?: "مجهول"
                        } else {
                            "مجهول"
                        }

                        val thumbnailObj = renderer.optJSONObject("thumbnail")
                        val thumbnailsArray = thumbnailObj?.optJSONArray("thumbnails")
                        var thumbnailUrl = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
                        if (thumbnailsArray != null && thumbnailsArray.length() > 0) {
                            thumbnailUrl = thumbnailsArray.optJSONObject(0)?.optString("url") ?: thumbnailUrl
                        }

                        videos.add(
                            PlaylistVideo(
                                videoId = videoId,
                                title = videoTitle,
                                uploader = uploader,
                                durationSeconds = lengthSeconds,
                                thumbnailUrl = thumbnailUrl
                            )
                        )
                    }
                } else {
                    for (key in json.keys()) {
                        findVideoRenderers(json.get(key), videos)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until json.length()) {
                    findVideoRenderers(json.get(i), videos)
                }
            }
        }
    }
}

data class PlaylistVideo(
    val videoId: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String
)
