package com.salab.accounting.features.attachments

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import com.salab.accounting.features.security.BackupCrypto

object AttachmentPrefs {
    private const val PREF_NAME = "salab_attachment_prefs"
    private const val KEY_ENABLED = "photo_attachments_enabled"
    private const val KEY_QUALITY = "photo_jpeg_quality"
    private const val KEY_MAX_DIM = "photo_max_dim_px"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getJpegQuality(context: Context): Int =
        prefs(context).getInt(KEY_QUALITY, 78).coerceIn(55, 92)

    fun setJpegQuality(context: Context, quality: Int) {
        prefs(context).edit().putInt(KEY_QUALITY, quality.coerceIn(55, 92)).apply()
    }

    fun getMaxDimensionPx(context: Context): Int =
        prefs(context).getInt(KEY_MAX_DIM, 1600).coerceIn(960, 2400)

    fun setMaxDimensionPx(context: Context, maxDimPx: Int) {
        prefs(context).edit().putInt(KEY_MAX_DIM, maxDimPx.coerceIn(960, 2400)).apply()
    }
}

object TxnAttachmentStore {

    private const val STORAGE_DIR_NAME = "txn_attachments"
    private const val CAMERA_TMP_DIR = "camera_tmp"
    private const val SHARE_CACHE_DIR = "shared_attachments"

    private fun storageDir(context: Context): File {
        val dir = File(context.filesDir, STORAGE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun fileFor(context: Context, fileName: String): File? {
        if (!TxnAttachmentCodec.isValidAttachmentFileName(fileName)) return null
        return File(storageDir(context), fileName.trim())
    }

    fun createTempCameraFile(context: Context): File {
        val dir = File(context.cacheDir, CAMERA_TMP_DIR)
        if (!dir.exists()) dir.mkdirs()
        // Prune stale temp files older than 24h
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < cutoff) {
                try { f.delete() } catch (_: Exception) {}
            }
        }
        return File(dir, "cam_${System.currentTimeMillis()}.jpg")
    }

    fun createCameraUri(context: Context, tempFile: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempFile)

    private fun readExifRotationDegrees(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun rotateIfNeeded(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return try {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        } catch (_: Exception) {
            src
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val targetW = (src.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetW, targetH, true)
    }

    fun saveCompressedFromUri(
        context: Context,
        uri: Uri,
        labelPrefix: String = "att",
        existingNames: List<String> = emptyList()
    ): String? {
        var decoded: Bitmap? = null
        var rotated: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val maxDim = AttachmentPrefs.getMaxDimensionPx(context)
            var sample = 1
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val rotationDeg = readExifRotationDegrees(context, uri)
            rotated = rotateIfNeeded(decoded, rotationDeg)
            scaled = scaleDownIfNeeded(rotated, maxDim)

            val quality = AttachmentPrefs.getJpegQuality(context)
            val ts = System.currentTimeMillis()
            var seq = existingNames.size
            var outName = TxnAttachmentCodec.buildNewFileName(labelPrefix, ts, seq)
            val dir = storageDir(context)
            while (File(dir, outName).exists() && seq < 999) {
                seq++
                outName = TxnAttachmentCodec.buildNewFileName(labelPrefix, ts, seq)
            }
            val outFile = File(dir, outName)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
            }
            if (outFile.exists() && outFile.length() > 0L) outName else null
        } catch (_: Exception) {
            null
        } finally {
            if (scaled != null && scaled !== rotated && scaled !== decoded && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (rotated != null && rotated !== decoded && !rotated.isRecycled) {
                rotated.recycle()
            }
            if (decoded != null && !decoded.isRecycled) {
                decoded.recycle()
            }
        }
    }

    fun loadScaledBitmap(context: Context, fileName: String, maxDimPx: Int): Bitmap? {
        return try {
            val file = fileFor(context, fileName) ?: return null
            if (!file.exists() || file.length() == 0L) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (min(bounds.outWidth, bounds.outHeight) / sample > maxDimPx * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    fun fileSizeBytes(context: Context, fileName: String): Long {
        val file = fileFor(context, fileName) ?: return 0L
        return if (file.exists() && file.isFile) file.length() else 0L
    }

    fun encodeFileBase64(context: Context, fileName: String, maxBytes: Long = 4L * 1024L * 1024L): String? {
        return try {
            val file = fileFor(context, fileName) ?: return null
            if (!file.exists() || !file.isFile || file.length() <= 0L || file.length() > maxBytes) return null
            BackupCrypto.encodeBase64(file.readBytes())
        } catch (_: Exception) {
            null
        }
    }

    fun saveFileFromBase64(context: Context, fileName: String, b64: String): Boolean {
        return try {
            val file = fileFor(context, fileName) ?: return false
            if (b64.isBlank()) return false
            val bytes = BackupCrypto.decodeBase64(b64)
            if (bytes.isEmpty()) return false
            file.writeBytes(bytes)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun deleteFile(context: Context, fileName: String): Boolean {
        return try {
            val file = fileFor(context, fileName) ?: return false
            if (file.exists()) file.delete() else false
        } catch (_: Exception) {
            false
        }
    }

    fun totalStorageBytes(context: Context): Long {
        return try {
            storageDir(context).listFiles()
                ?.filter { it.isFile && TxnAttachmentCodec.isValidAttachmentFileName(it.name) }
                ?.sumOf { it.length() } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun totalAttachmentCount(context: Context): Int {
        return try {
            storageDir(context).listFiles()
                ?.count { it.isFile && TxnAttachmentCodec.isValidAttachmentFileName(it.name) } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    fun shareAttachment(
        context: Context,
        fileName: String,
        title: String = "Share Bill / Bilty Photo"
    ): Boolean {
        return try {
            val src = fileFor(context, fileName) ?: return false
            if (!src.exists() || src.length() == 0L) {
                Toast.makeText(context, "Photo file nahi mili", Toast.LENGTH_SHORT).show()
                return false
            }
            val cacheDir = File(context.cacheDir, SHARE_CACHE_DIR)
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val cacheCopy = File(cacheDir, src.name)
            src.copyTo(cacheCopy, overwrite = true)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheCopy)
            val mime = if (src.name.lowercase().endsWith(".png")) "image/png" else "image/jpeg"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
