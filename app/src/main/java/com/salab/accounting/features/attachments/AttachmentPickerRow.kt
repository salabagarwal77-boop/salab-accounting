package com.salab.accounting.features.attachments

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AttachmentSectionCard(
    attachments: List<String>,
    isViewMode: Boolean,
    onAttachmentsChanged: (List<String>) -> Unit,
    labelPrefix: String = "bilty",
    title: String = "Bilty (LR) & Bill Photos",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer

    var isSavingPhoto by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var previewFileName by remember { mutableStateOf<String?>(null) }
    var newlyAddedNames by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun handleSavedUri(uri: Uri, tempFileToClean: File? = null) {
        if (attachments.size >= TxnAttachmentCodec.MAX_ATTACHMENTS) {
            Toast.makeText(context, "Max ${TxnAttachmentCodec.MAX_ATTACHMENTS} photos allowed", Toast.LENGTH_SHORT).show()
            try { tempFileToClean?.delete() } catch (_: Exception) {}
            return
        }
        isSavingPhoto = true
        scope.launch {
            val savedName = withContext(Dispatchers.IO) {
                val res = TxnAttachmentStore.saveCompressedFromUri(context, uri, labelPrefix, attachments)
                try { tempFileToClean?.delete() } catch (_: Exception) {}
                res
            }
            isSavingPhoto = false
            if (savedName != null) {
                newlyAddedNames = newlyAddedNames + savedName
                onAttachmentsChanged(TxnAttachmentCodec.addAttachmentName(attachments, savedName))
            } else {
                Toast.makeText(context, "Photo save nahi ho saki", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            handleSavedUri(uri)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok: Boolean ->
        val tmp = pendingCameraFile
        pendingCameraFile = null
        if (ok && tmp != null && tmp.exists() && tmp.length() > 0L) {
            handleSavedUri(Uri.fromFile(tmp), tempFileToClean = tmp)
        } else {
            try { tmp?.delete() } catch (_: Exception) {}
        }
    }

    fun launchCamera() {
        try {
            val tmp = TxnAttachmentStore.createTempCameraFile(context)
            val uri = TxnAttachmentStore.createCameraUri(context, tmp)
            pendingCameraFile = tmp
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            pendingCameraFile = null
            Toast.makeText(context, "Camera open error: ${e.message ?: "unavailable"}", Toast.LENGTH_SHORT).show()
        }
    }

    fun removeAttachment(name: String) {
        if (name in newlyAddedNames) {
            newlyAddedNames = newlyAddedNames - name
            scope.launch(Dispatchers.IO) {
                TxnAttachmentStore.deleteFile(context, name)
            }
        }
        onAttachmentsChanged(TxnAttachmentCodec.removeAttachmentName(attachments, name))
    }

    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.8.dp, BorderSubtle),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(primarySoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, tint = primaryTone, modifier = Modifier.size(16.dp))
                    }
                    Column {
                        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        Text(
                            "Offline compressed JPEG • ${attachments.size}/${TxnAttachmentCodec.MAX_ATTACHMENTS}",
                            fontSize = 10.5.sp,
                            color = TextMuted
                        )
                    }
                }
                if (isSavingPhoto) {
                    CircularProgressIndicator(
                        color = primaryTone,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    attachments.forEach { fileName ->
                        AttachmentThumbnailTile(
                            fileName = fileName,
                            showRemove = !isViewMode,
                            onClick = { previewFileName = fileName },
                            onRemove = { removeAttachment(fileName) }
                        )
                    }
                }
            } else {
                Text(
                    "Transport bilty (LR) ya purchase bill ki photo offline save karein.",
                    fontSize = 11.5.sp,
                    color = TextMuted
                )
            }

            if (!isViewMode && attachments.size < TxnAttachmentCodec.MAX_ATTACHMENTS) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !isSavingPhoto,
                        onClick = { launchCamera() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.9.dp, BorderSubtle),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Camera", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        enabled = !isSavingPhoto,
                        onClick = {
                            try {
                                galleryLauncher.launch("image/*")
                            } catch (e: Exception) {
                                Toast.makeText(context, "Gallery error: ${e.message ?: "unavailable"}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.9.dp, BorderSubtle),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Gallery", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    previewFileName?.let { fileName ->
        AttachmentViewerDialog(
            fileName = fileName,
            canDelete = !isViewMode,
            onShare = { TxnAttachmentStore.shareAttachment(context, fileName) },
            onDelete = {
                previewFileName = null
                removeAttachment(fileName)
            },
            onDismiss = { previewFileName = null }
        )
    }
}

@Composable
private fun AttachmentThumbnailTile(
    fileName: String,
    showRemove: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(fileName) { mutableStateOf<Bitmap?>(null) }
    var loadDone by remember(fileName) { mutableStateOf(false) }

    LaunchedEffect(fileName) {
        thumb = withContext(Dispatchers.IO) {
            TxnAttachmentStore.loadScaledBitmap(context, fileName, maxDimPx = 220)
        }
        loadDone = true
    }

    Box(modifier = Modifier.size(80.dp)) {
        Surface(
            color = SurfaceTonal,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.8.dp, BorderSubtle),
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
        ) {
            val bmp = thumb
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Attached photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    if (!loadDone) {
                        CircularProgressIndicator(strokeWidth = 1.5.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Default.BrokenImage, contentDescription = "Missing photo", tint = TextMuted, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        if (showRemove) {
            Surface(
                color = SaleRed,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Close, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

@Composable
fun AttachmentViewerDialog(
    fileName: String,
    canDelete: Boolean,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(fileName) { mutableStateOf<Bitmap?>(null) }
    var fileSize by remember(fileName) { mutableStateOf(0L) }
    var loaded by remember(fileName) { mutableStateOf(false) }

    var scale by remember(fileName) { mutableStateOf(1f) }
    var offsetX by remember(fileName) { mutableStateOf(0f) }
    var offsetY by remember(fileName) { mutableStateOf(0f) }

    LaunchedEffect(fileName) {
        val pair = withContext(Dispatchers.IO) {
            val sz = TxnAttachmentStore.fileSizeBytes(context, fileName)
            val bmp = TxnAttachmentStore.loadScaledBitmap(context, fileName, maxDimPx = 1600)
            bmp to sz
        }
        bitmap = pair.first
        fileSize = pair.second
        loaded = true
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0F19))
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 64.dp, horizontal = 8.dp)
                        .pointerInput(fileName) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                if (nextScale > 1f) {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (!loaded) {
                        CircularProgressIndicator(color = Color.White)
                    } else {
                        Text("Photo file device par nahi mili.", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
                    }
                }
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(fileName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${TxnAttachmentCodec.formatStorageSize(fileSize)} • Pinch to zoom",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 10.5.sp
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
                }
                if (canDelete) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = Color(0xFFF87171))
                    }
                }
            }
        }
    }
}
