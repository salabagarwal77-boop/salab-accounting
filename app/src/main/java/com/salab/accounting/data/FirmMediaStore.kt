package com.salab.accounting.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.salab.accounting.ui.AppPrefs
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

object FirmMediaStore {

    private fun mediaDir(context: Context): File {
        val dir = File(context.filesDir, "firm_media")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun fileFor(context: Context, firmId: Long, kind: String): File =
        File(mediaDir(context), "${kind}_$firmId.png")

    private fun getPathPref(context: Context, firmId: Long, kind: String): String =
        if (kind == "logo") AppPrefs.getFirmLogoPath(context, firmId)
        else AppPrefs.getFirmSignPath(context, firmId)

    private fun setPathPref(context: Context, firmId: Long, kind: String, path: String) {
        if (kind == "logo") AppPrefs.setFirmLogoPath(context, firmId, path)
        else AppPrefs.setFirmSignPath(context, firmId, path)
    }

    private fun scaleBitmap(src: Bitmap, maxW: Int, maxH: Int): Bitmap {
        if (src.width <= maxW && src.height <= maxH) return src
        val ratio = min(maxW.toFloat() / src.width.toFloat(), maxH.toFloat() / src.height.toFloat())
        val tw = (src.width * ratio).toInt().coerceAtLeast(1)
        val th = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, tw, th, true)
    }

    fun saveImageFromUri(context: Context, uri: Uri, firmId: Long, kind: String): String {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val maxDim = if (kind == "logo") 360 else 460
            var sample = 1
            while (boundsOpts.outWidth / sample > maxDim * 2 || boundsOpts.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return ""

            val maxW = if (kind == "logo") 320 else 420
            val maxH = if (kind == "logo") 320 else 160
            val scaled = scaleBitmap(decoded, maxW, maxH)
            val outFile = fileFor(context, firmId, kind)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 90, fos)
            }
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
            setPathPref(context, firmId, kind, outFile.absolutePath)
            outFile.absolutePath
        } catch (_: Exception) {
            ""
        }
    }

    fun loadBitmap(context: Context, firmId: Long, kind: String): Bitmap? {
        return try {
            val prefPath = getPathPref(context, firmId, kind)
            val file = if (prefPath.isNotBlank()) File(prefPath) else fileFor(context, firmId, kind)
            if (!file.exists() || file.length() == 0L) null
            else BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    fun hasImage(context: Context, firmId: Long, kind: String): Boolean {
        val prefPath = getPathPref(context, firmId, kind)
        val file = if (prefPath.isNotBlank()) File(prefPath) else fileFor(context, firmId, kind)
        return file.exists() && file.length() > 0L
    }

    fun deleteImage(context: Context, firmId: Long, kind: String) {
        try {
            val prefPath = getPathPref(context, firmId, kind)
            if (prefPath.isNotBlank()) {
                val f = File(prefPath)
                if (f.exists()) f.delete()
            }
            val def = fileFor(context, firmId, kind)
            if (def.exists()) def.delete()
            setPathPref(context, firmId, kind, "")
        } catch (_: Exception) {}
    }

    fun deleteAllMediaForFirm(context: Context, firmId: Long) {
        deleteImage(context, firmId, "logo")
        deleteImage(context, firmId, "sign")
    }

    fun encodeFirmImageBase64(context: Context, firmId: Long, kind: String): String {
        return try {
            val prefPath = getPathPref(context, firmId, kind)
            val file = if (prefPath.isNotBlank()) File(prefPath) else fileFor(context, firmId, kind)
            if (!file.exists() || file.length() == 0L || file.length() > 900_000L) ""
            else Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun saveImageFromBase64(context: Context, base64: String, firmId: Long, kind: String): String {
        if (base64.isBlank()) return ""
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (bytes.isEmpty()) return ""
            val outFile = fileFor(context, firmId, kind)
            FileOutputStream(outFile).use { it.write(bytes) }
            setPathPref(context, firmId, kind, outFile.absolutePath)
            outFile.absolutePath
        } catch (_: Exception) {
            ""
        }
    }
}
