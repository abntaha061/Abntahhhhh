package com.example.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.DownloadItem
import com.example.utils.PlaylistVideo
import com.example.utils.StreamFormat
import com.example.utils.VideoMetadata
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: DownloadViewModel) {
    val context = LocalContext.current
    
    // Arabic Layout Direction Support (RTL)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        val urlInput by viewModel.urlInput.collectAsState()
        val isLoading by viewModel.isLoading.collectAsState()
        val errorMessage by viewModel.errorMessage.collectAsState()
        val videoMetadata by viewModel.videoMetadata.collectAsState()
        val playlistMetadata by viewModel.playlistMetadata.collectAsState()
        
        val showFormatDialog by viewModel.showFormatDialog.collectAsState()
        val showPlaylistDialog by viewModel.showPlaylistDialog.collectAsState()
        val downloadHistory by viewModel.downloadHistory.collectAsState()
        
        var selectedTab by remember { mutableStateOf(0) } // 0: الحالية, 1: السجل
        
        // Handle runtime notification permission for Android 13+
        val notificationPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            if (!isGranted) {
                Toast.makeText(context, "الرجاء تفعيل الإشعارات لتتبع التحميل في الخلفية", Toast.LENGTH_LONG).show()
            }
        }
        
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        // Custom Deep Indigo Theme Colors
        val bgBrush = Brush.verticalGradient(
            colors = listOf(Color(0xFF0D0E15), Color(0xFF151829))
        )
        val accentColor = Color(0xFFE91E63) // Premium Pink/Magenta Accent
        val cardBg = Color(0xFF1E213A)
        val cardBorderColor = Color(0xFF2C315E)

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.DownloadForOffline,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "منزل اليوتيوب السريع",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    color = Color.White
                                )
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color(0xFF0D0E15)
                    )
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgBrush)
                    .padding(innerPadding)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                ) {
                    // Header/Intro Card
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    // URL Input Section
                    Text(
                        text = "أدخل رابط الفيديو أو قائمة التشغيل للبدء:",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(cardBg)
                            .border(1.dp, cardBorderColor, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        
                        TextField(
                            value = urlInput,
                            onValueChange = { viewModel.onUrlChange(it) },
                            placeholder = { Text("مثال: https://youtube.com/watch?v=...", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = { viewModel.processUrl() }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("url_input_field")
                        )

                        if (urlInput.isNotEmpty()) {
                            IconButton(onClick = { viewModel.clearInput() }) {
                                Icon(Icons.Default.Clear, contentDescription = "مسح", tint = Color.White.copy(alpha = 0.7f))
                            }
                        }

                        // Clipboard Paste Button
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clipData = clipboard.primaryClip
                                if (clipData != null && clipData.itemCount > 0) {
                                    val text = clipData.getItemAt(0).text?.toString() ?: ""
                                    viewModel.onUrlChange(text)
                                }
                            },
                            modifier = Modifier.testTag("paste_button")
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "لصق الرابط", tint = accentColor)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Extract Button
                    Button(
                        onClick = { viewModel.processUrl() },
                        enabled = !isLoading && urlInput.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            disabledContainerColor = accentColor.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("search_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("جاري قراءة الرابط واستخراج الجودات...", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Search, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("تحليل الرابط واستخراج البيانات", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Error Message
                    AnimatedVisibility(
                        visible = errorMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        errorMessage?.let { msg ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF421D24)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .border(1.dp, Color(0xFFE91E63).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Error, contentDescription = null, tint = accentColor)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = msg,
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Tab Selection (Active Downloads vs History)
                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = Color.Transparent,
                        contentColor = accentColor,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                color = accentColor,
                                height = 3.dp
                            )
                        },
                        divider = {
                            HorizontalDivider(color = cardBorderColor)
                        }
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = {
                                val activeCount = downloadHistory.count { it.status == "DOWNLOADING" || it.status == "PENDING" || it.status == "PAUSED" }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (selectedTab == 0) Icons.Filled.PlayArrow else Icons.Outlined.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "التحميلات الحالية ($activeCount)",
                                        fontSize = 14.sp,
                                        fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selectedTab == 0) Color.White else Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = {
                                val completedCount = downloadHistory.count { it.status == "COMPLETED" || it.status == "FAILED" }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (selectedTab == 1) Icons.Filled.History else Icons.Outlined.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "سجل التحميلات ($completedCount)",
                                        fontSize = 14.sp,
                                        fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selectedTab == 1) Color.White else Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Downloads List Section
                    Box(modifier = Modifier.weight(1f)) {
                        val activeItems = downloadHistory.filter { it.status == "DOWNLOADING" || it.status == "PENDING" || it.status == "PAUSED" }
                        val completedItems = downloadHistory.filter { it.status == "COMPLETED" || it.status == "FAILED" }
                        
                        val displayedList = if (selectedTab == 0) activeItems else completedItems

                        if (displayedList.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (selectedTab == 0) Icons.Default.CloudDownload else Icons.Default.FolderZip,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.15f),
                                        modifier = Modifier.size(80.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = if (selectedTab == 0) "لا توجد أي تحميلات جارية حالياً." else "سجل التحميلات فارغ تماماً.",
                                        color = Color.White.copy(alpha = 0.4f),
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (selectedTab == 0) "قم بلصق رابط فيديو واضغط تحليل للتحميل." else "الفيديوهات المكتملة ستظهر هنا.",
                                        color = Color.White.copy(alpha = 0.3f),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(displayedList, key = { it.id }) { item ->
                                    DownloadItemCard(
                                        item = item,
                                        onPause = { viewModel.pauseDownload(item.id) },
                                        onResume = { viewModel.resumeDownload(item.id) },
                                        onCancel = { viewModel.cancelDownload(item.id) },
                                        onDelete = { viewModel.deleteHistoryItem(item) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Video Format Dialog (ytdlnis-like popup)
                if (showFormatDialog) {
                    videoMetadata?.let { meta ->
                        FormatSelectionDialog(
                            metadata = meta,
                            onDismiss = { viewModel.dismissFormatDialog() },
                            onSelectFormat = { fmt -> viewModel.startSingleDownload(meta, fmt) }
                        )
                    }
                }

                // Playlist Dialog
                if (showPlaylistDialog) {
                    playlistMetadata?.let { meta ->
                        PlaylistSelectionDialog(
                            title = meta.first,
                            videos = meta.second,
                            onDismiss = { viewModel.dismissPlaylistDialog() },
                            onConfirmDownload = { list -> viewModel.startPlaylistDownloads(meta.first, list) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadItemCard(
    item: DownloadItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val cardBg = Color(0xFF1E213A)
    val cardBorderColor = Color(0xFF2C315E)
    val accentColor = Color(0xFFE91E63)

    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, cardBorderColor, RoundedCornerShape(16.dp))
            .animateContentSize()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                // Thumbnail
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 110.dp, height = 70.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.2f))
                )
                
                Spacer(modifier = Modifier.width(12.dp))
                
                // Details
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SuggestionChip(
                            onClick = {},
                            label = { Text(item.formatQuality, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                labelColor = Color.White.copy(alpha = 0.8f),
                                containerColor = Color.White.copy(alpha = 0.05f)
                            ),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.height(24.dp)
                        )
                        if (item.playlistTitle != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "قائمة: ${item.playlistTitle}",
                                color = accentColor.copy(alpha = 0.8f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Progress Section
            val isCompleted = item.status == "COMPLETED"
            val isFailed = item.status == "FAILED"
            val isDownloading = item.status == "DOWNLOADING"
            val isPaused = item.status == "PAUSED"
            val isPending = item.status == "PENDING"

            if (isDownloading || isPaused || isPending) {
                // Progress Bar
                LinearProgressIndicator(
                    progress = { item.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Stats: MB/MB, Speed, ETA
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val downloadedMB = String.format("%.1f", item.downloadedSize / (1024.0 * 1024.0))
                    val totalMB = String.format("%.1f", item.fileSize / (1024.0 * 1024.0))
                    
                    Text(
                        text = "$downloadedMB ميجا / $totalMB ميجا (${item.progress}%)",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )

                    if (isDownloading && item.downloadSpeed.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = accentColor, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${item.downloadSpeed} • ${item.eta}",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                        }
                    } else if (isPaused) {
                        Text(
                            text = "تم الإيقاف مؤقتاً",
                            color = Color.Yellow.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else if (isPending) {
                        Text(
                            text = "في قائمة الانتظار...",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Control Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (isDownloading) {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = "إيقاف مؤقت", tint = Color.White)
                        }
                    } else if (isPaused) {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "استئناف", tint = Color.Green)
                        }
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "إلغاء وحذف", tint = Color.Red.copy(alpha = 0.8f))
                    }
                }
            } else {
                // Completed or Failed States
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isCompleted) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.Green, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("اكتمل التحميل بنجاح", color = Color.Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Error, contentDescription = null, tint = Color.Red, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("فشل التحميل", color = Color.Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row {
                        // File info details
                        if (isCompleted) {
                            val sizeMB = String.format("%.1f", item.fileSize / (1024.0 * 1024.0))
                            Text(
                                "$sizeMB ميجابايت",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp)
                            )
                        }
                        
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "حذف من السجل", tint = Color.White.copy(alpha = 0.6f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FormatSelectionDialog(
    metadata: VideoMetadata,
    onDismiss: () -> Unit,
    onSelectFormat: (StreamFormat) -> Unit
) {
    val accentColor = Color(0xFFE91E63)
    val cardBg = Color(0xFF1E213A)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1122)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.85f)
                .border(1.dp, Color(0xFF2C315E), RoundedCornerShape(24.dp))
                .padding(4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header details
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "تفاصيل خيارات التحميل",
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Short Video Overview Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(10.dp)) {
                        Box {
                            AsyncImage(
                                model = metadata.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 110.dp, height = 75.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            // Duration tag
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                val min = metadata.durationSeconds / 60
                                val sec = metadata.durationSeconds % 60
                                Text(
                                    String.format("%02d:%02d", min, sec),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                metadata.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "القناة: ${metadata.author}",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    "الجودات والصيغ المتوفرة:",
                    color = accentColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                // Separating into Merged qualities and Separate qualities
                val formatsList = metadata.formats
                val mergedFormats = formatsList.filter { !it.isAudioOnly && !it.isVideoOnly }
                val separateVideoFormats = formatsList.filter { it.isVideoOnly }
                val audioFormats = formatsList.filter { it.isAudioOnly }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (mergedFormats.isNotEmpty()) {
                        item {
                            CategoryHeader("فيديو + صوت (مباشر وموصى به)")
                        }
                        items(mergedFormats) { format ->
                            FormatRow(format = format, onClick = { onSelectFormat(format) })
                        }
                    }

                    if (audioFormats.isNotEmpty()) {
                        item {
                            CategoryHeader("صوت فقط (مثالي للأغاني والمحاضرات)")
                        }
                        items(audioFormats) { format ->
                            FormatRow(format = format, onClick = { onSelectFormat(format) })
                        }
                    }

                    if (separateVideoFormats.isNotEmpty()) {
                        item {
                            CategoryHeader("فيديو عالي الدقة فقط (بدون صوت)")
                        }
                        items(separateVideoFormats) { format ->
                            FormatRow(format = format, onClick = { onSelectFormat(format) })
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun CategoryHeader(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
fun FormatRow(format: StreamFormat, onClick: () -> Unit) {
    val accentColor = Color(0xFFE91E63)
    val containerBg = Color(0xFF1E213A)
    val isAudio = format.isAudioOnly
    
    Card(
        colors = CardDefaults.cardColors(containerColor = containerBg),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isAudio) Icons.Default.MusicNote else Icons.Default.Movie,
                    contentDescription = null,
                    tint = if (isAudio) Color(0xFF00BCD4) else accentColor,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                
                Column {
                    Text(
                        text = format.qualityLabel,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "الحاوية: ${format.container.uppercase()}",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 11.sp
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = format.sizeString,
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.ArrowCircleDown,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun PlaylistSelectionDialog(
    title: String,
    videos: List<PlaylistVideo>,
    onDismiss: () -> Unit,
    onConfirmDownload: (List<PlaylistVideo>) -> Unit
) {
    val accentColor = Color(0xFFE91E63)
    val cardBg = Color(0xFF1E213A)
    val selectedVideos = remember { mutableStateListOf<PlaylistVideo>().apply { addAll(videos) } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1122)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.85f)
                .border(1.dp, Color(0xFF2C315E), RoundedCornerShape(24.dp))
                .padding(4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "قائمة تشغيل: $title",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.8f)
                        )
                        Text(
                            "تم العثور على ${videos.size} فيديو",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Select All / Deselect All Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            if (selectedVideos.size == videos.size) {
                                selectedVideos.clear()
                            } else {
                                selectedVideos.clear()
                                selectedVideos.addAll(videos)
                            }
                        }
                    ) {
                        Text(
                            if (selectedVideos.size == videos.size) "إلغاء تحديد الكل" else "تحديد الكل",
                            color = accentColor,
                            fontSize = 12.sp
                        )
                    }

                    Text(
                        "محدد: ${selectedVideos.size} فيديو",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Scrollable Videos List
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(videos) { video ->
                        val isSelected = selectedVideos.contains(video)
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) cardBg else Color.Transparent
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isSelected) selectedVideos.remove(video) else selectedVideos.add(video)
                                }
                                .border(
                                    1.dp,
                                    if (isSelected) accentColor.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.05f),
                                    RoundedCornerShape(12.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = {
                                        if (isSelected) selectedVideos.remove(video) else selectedVideos.add(video)
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = accentColor)
                                )
                                
                                AsyncImage(
                                    model = video.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 80.dp, height = 50.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                                
                                Spacer(modifier = Modifier.width(10.dp))
                                
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        video.title,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "القناة: ${video.uploader}",
                                        color = Color.White.copy(alpha = 0.5f),
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Action Confirm Button
                Button(
                    onClick = { onConfirmDownload(selectedVideos.toList()) },
                    enabled = selectedVideos.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        disabledContainerColor = accentColor.copy(alpha = 0.3f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        "تحميل الفيديوهات المحددة في الخلفية (${selectedVideos.size})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
