package com.salab.accounting.features.barcode

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.HapticFeedbackConstants
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.salab.accounting.ui.theme.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

object ReorderPrefs {
    private const val PREF_NAME = "salab_reorder_prefs"
    private const val KEY_AUTO_REORDER_ON = "auto_reorder_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_REORDER_ON, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_REORDER_ON, enabled).apply()
    }
}

/**
 * Full-screen offline Barcode Scanner Sheet:
 * 1. Built-in Camera2 + pure-Kotlin Code-128B / EAN-13 luminance scanline decoder (no external Gradle deps).
 * 2. USB / Bluetooth HID barcode gun keyboard-wedge input field (instant Enter match).
 * 3. Optional External ZXing Intent fallback for damaged/QR barcodes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeScannerSheet(
    title: String = "Scan Barcode",
    onCodeScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    var hasCamPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var manualCode by remember { mutableStateOf("") }
    var torchOn by remember { mutableStateOf(false) }
    var camStatusMsg by remember { mutableStateOf("") }
    val deliveredOnce = remember { AtomicBoolean(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCamPerm = granted
        if (!granted) {
            camStatusMsg = "Camera permission denied — neeche USB/BT scanner ya manual code dalein."
        }
    }

    val externalScanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val scanned = res.data?.getStringExtra("SCAN_RESULT")?.trim().orEmpty()
            if (scanned.isNotEmpty() && deliveredOnce.compareAndSet(false, true)) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                onCodeScanned(scanned)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCamPerm) {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0F19),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B0F19)),
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                },
                title = {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                },
                actions = {
                    if (hasCamPerm) {
                        IconButton(onClick = { torchOn = !torchOn }) {
                            Icon(
                                if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                contentDescription = "Torch",
                                tint = if (torchOn) Color(0xFFFACC15) else Color.White
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Camera viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (hasCamPerm) {
                    Camera2BarcodePreview(
                        torchOn = torchOn,
                        onError = { camStatusMsg = it },
                        onDecoded = { code ->
                            if (deliveredOnce.compareAndSet(false, true)) {
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onCodeScanned(code)
                            }
                        }
                    )
                    // Aiming frame & laser line
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.84f)
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Transparent)
                    ) {
                        Surface(
                            color = Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, Color(0xFF22C55E)),
                            modifier = Modifier.fillMaxSize()
                        ) {}
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .fillMaxWidth(0.92f)
                                .height(2.dp)
                                .background(Color(0xFFEF4444))
                        )
                    }
                    Text(
                        camStatusMsg.ifBlank { "Code-128B / EAN-13 barcode red line par seedha rakhein" },
                        color = if (camStatusMsg.isNotBlank()) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.9f),
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                            .background(Color.Black.copy(alpha = if (camStatusMsg.isNotBlank()) 0.8f else 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                        Text(
                            camStatusMsg.ifBlank { "Offline barcode scanning ke liye Camera permission allow karein." },
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp
                        )
                        Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("Allow Camera")
                        }
                    }
                }
            }

            // Bottom HID Gun / Manual Input + External ZXing App Fallback
            Surface(color = CardWhite, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "USB/BT Barcode Gun ya Manual Entry",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDark
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualCode,
                            onValueChange = { manualCode = it },
                            placeholder = { Text("Scan gun / type code...", fontSize = 13.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                val cleaned = manualCode.trim()
                                if (cleaned.isNotEmpty() && deliveredOnce.compareAndSet(false, true)) {
                                    onCodeScanned(cleaned)
                                }
                            }),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val cleaned = manualCode.trim()
                                if (cleaned.isEmpty()) {
                                    Toast.makeText(context, "Code enter karein", Toast.LENGTH_SHORT).show()
                                } else if (deliveredOnce.compareAndSet(false, true)) {
                                    onCodeScanned(cleaned)
                                }
                            },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("Use", fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            try {
                                val zxing = Intent("com.google.zxing.client.android.SCAN").apply {
                                    putExtra("PROMPT_MESSAGE", "Scan barcode or QR")
                                }
                                externalScanLauncher.launch(zxing)
                            } catch (_: Exception) {
                                Toast.makeText(context, "External scanner app installed nahi hai — built-in camera ya HID gun use karein.", Toast.LENGTH_LONG).show()
                            }
                        }) {
                            Text("Open External Scanner App", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun Camera2BarcodePreview(
    torchOn: Boolean,
    onError: (String) -> Unit,
    onDecoded: (String) -> Unit
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(context.mainLooper) }
    val lastScanMs = remember { AtomicLong(0L) }
    val activeTorch = rememberUpdatedState(torchOn)

    val holder = remember {
        object {
            @Volatile var isClosed: Boolean = false
            var thread: HandlerThread? = null
            var bgHandler: Handler? = null
            var camera: CameraDevice? = null
            var session: CameraCaptureSession? = null
            var reader: ImageReader? = null
            var previewSurface: Surface? = null
            var previewReq: CaptureRequest.Builder? = null
            var textureView: TextureView? = null
            var sensorOrientation: Int = 90
        }
    }

    fun reportErrorMain(msg: String) {
        mainHandler.post { onError(msg) }
    }

    fun closeCamera() {
        synchronized(holder) {
            if (holder.isClosed && holder.thread == null && holder.camera == null && holder.previewSurface == null) {
                return
            }
            holder.isClosed = true
            try { holder.session?.close() } catch (_: Exception) {}
            try { holder.camera?.close() } catch (_: Exception) {}
            try { holder.reader?.close() } catch (_: Exception) {}
            try { holder.previewSurface?.release() } catch (_: Exception) {}
            try { holder.thread?.quitSafely() } catch (_: Exception) {}
            holder.session = null
            holder.camera = null
            holder.reader = null
            holder.previewSurface = null
            holder.previewReq = null
            holder.thread = null
            holder.bgHandler = null
        }
    }

    LaunchedEffect(torchOn) {
        val sess = holder.session
        val req = holder.previewReq
        if (sess != null && req != null) {
            try {
                req.set(
                    CaptureRequest.FLASH_MODE,
                    if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
                sess.setRepeatingRequest(req.build(), null, holder.bgHandler)
            } catch (_: Exception) {}
        }
    }

    DisposableEffect(Unit) {
        onDispose { closeCamera() }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                holder.textureView = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        try {
                            synchronized(holder) {
                                holder.isClosed = false
                            }
                            val t = HandlerThread("SalabBarcodeCam").apply { start() }
                            val bg = Handler(t.looper)
                            synchronized(holder) {
                                holder.thread = t
                                holder.bgHandler = bg
                            }

                            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                            val camId = cm.cameraIdList.firstOrNull { id ->
                                cm.getCameraCharacteristics(id)
                                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                            } ?: cm.cameraIdList.firstOrNull()
                            if (camId == null) {
                                reportErrorMain("Back camera available nahi hai.")
                                closeCamera()
                                return
                            }
                            val sensorOrient = cm.getCameraCharacteristics(camId)
                                .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                            synchronized(holder) {
                                holder.sensorOrientation = sensorOrient
                            }

                            st.setDefaultBufferSize(1280, 720)
                            val previewSurface = Surface(st)
                            val ir = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
                            synchronized(holder) {
                                holder.previewSurface = previewSurface
                                holder.reader = ir
                            }

                            ir.setOnImageAvailableListener({ reader ->
                                val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                                try {
                                    val now = System.currentTimeMillis()
                                    if (now - lastScanMs.get() >= 110L) {
                                        lastScanMs.set(now)
                                        val plane = img.planes[0]
                                        val buf = plane.buffer
                                        val rowStride = plane.rowStride
                                        val pxStride = plane.pixelStride
                                        val imgW = img.width
                                        val imgH = img.height
                                        val limit = buf.limit()
                                        val offsetsPrimary = intArrayOf(0, -14, 14, -28, 28)
                                        val offsetsFallback = intArrayOf(0, -24, 24)
                                        val rowArr = IntArray(imgW)
                                        val colArr = IntArray(imgH)

                                        fun scanHorizontalRows(offs: IntArray): String? {
                                            for (dy in offs) {
                                                val ry = (imgH / 2 + dy).coerceIn(0, imgH - 1)
                                                val rowBase = ry * rowStride
                                                for (x in 0 until imgW) {
                                                    val idx = rowBase + x * pxStride
                                                    if (idx < limit) rowArr[x] = buf.get(idx).toInt() and 0xFF
                                                }
                                                val dec = BarcodeLogic.decodeLuminanceRow(rowArr)
                                                if (!dec.isNullOrBlank()) return dec
                                            }
                                            return null
                                        }

                                        fun scanVerticalCols(offs: IntArray): String? {
                                            for (dx in offs) {
                                                val cx = (imgW / 2 + dx).coerceIn(0, imgW - 1)
                                                val colBase = cx * pxStride
                                                for (y in 0 until imgH) {
                                                    val idx = y * rowStride + colBase
                                                    if (idx < limit) colArr[y] = buf.get(idx).toInt() and 0xFF
                                                }
                                                val dec = BarcodeLogic.decodeLuminanceRow(colArr)
                                                if (!dec.isNullOrBlank()) return dec
                                            }
                                            return null
                                        }

                                        // Most Android back cameras have sensorOrientation=90/270, so screen-horizontal red line is a sensor column.
                                        val decoded = if (holder.sensorOrientation % 180 != 0) {
                                            scanVerticalCols(offsetsPrimary) ?: scanHorizontalRows(offsetsFallback)
                                        } else {
                                            scanHorizontalRows(offsetsPrimary) ?: scanVerticalCols(offsetsFallback)
                                        }
                                        if (!decoded.isNullOrBlank()) {
                                            mainHandler.post { onDecoded(decoded) }
                                        }
                                    }
                                } catch (_: Exception) {
                                } finally {
                                    img.close()
                                }
                            }, bg)

                            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                                override fun onOpened(cam: CameraDevice) {
                                    val alreadyClosed = synchronized(holder) {
                                        if (holder.isClosed) {
                                            true
                                        } else {
                                            holder.camera = cam
                                            false
                                        }
                                    }
                                    if (alreadyClosed) {
                                        try { cam.close() } catch (_: Exception) {}
                                        return
                                    }
                                    mainHandler.post { onError("") }
                                    try {
                                        val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                            addTarget(previewSurface)
                                            addTarget(ir.surface)
                                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                            set(
                                                CaptureRequest.FLASH_MODE,
                                                if (activeTorch.value) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                                            )
                                        }
                                        synchronized(holder) {
                                            if (holder.isClosed) return
                                            holder.previewReq = req
                                        }
                                        @Suppress("DEPRECATION")
                                        cam.createCaptureSession(
                                            listOf(previewSurface, ir.surface),
                                            object : CameraCaptureSession.StateCallback() {
                                                override fun onConfigured(session: CameraCaptureSession) {
                                                    val closedNow = synchronized(holder) {
                                                        if (holder.isClosed) {
                                                            true
                                                        } else {
                                                            holder.session = session
                                                            false
                                                        }
                                                    }
                                                    if (closedNow) {
                                                        try { session.close() } catch (_: Exception) {}
                                                        return
                                                    }
                                                    try {
                                                        session.setRepeatingRequest(req.build(), null, bg)
                                                    } catch (_: Exception) {}
                                                }
                                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                                    reportErrorMain("Camera session configure failed.")
                                                }
                                            },
                                            bg
                                        )
                                    } catch (e: Exception) {
                                        reportErrorMain("Camera start error: ${e.message}")
                                    }
                                }

                                override fun onDisconnected(cam: CameraDevice) {
                                    try { cam.close() } catch (_: Exception) {}
                                    synchronized(holder) {
                                        if (holder.camera == cam) holder.camera = null
                                    }
                                }
                                override fun onError(cam: CameraDevice, error: Int) {
                                    try { cam.close() } catch (_: Exception) {}
                                    synchronized(holder) {
                                        if (holder.camera == cam) holder.camera = null
                                    }
                                    reportErrorMain("Camera busy (code $error)")
                                }
                            }, bg)
                        } catch (e: Exception) {
                            reportErrorMain("Camera init error: ${e.message}")
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        closeCamera()
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        }
    )
}
