package com.salab.accounting.features.drivebackup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.salab.accounting.features.security.BackupCrypto
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DriveBackupPrefs {
    private const val PREF_NAME = "salab_drive_backup_prefs"
    private const val SECURITY_PREF_NAME = "salab_security_prefs"

    private const val KEY_FEATURE_ENABLED = "drive_sync_feature_enabled"
    private const val KEY_FOLDER_URI = "saf_folder_uri"
    private const val KEY_FOLDER_LABEL = "saf_folder_label"
    private const val KEY_AUTO_SYNC = "saf_auto_sync_enabled"
    private const val KEY_AUTO_MODE = "saf_auto_sync_mode" // daily | weekly
    private const val KEY_LAST_SYNC_TS = "saf_last_sync_ts"
    private const val KEY_AUTO_ENCRYPT_PW = "encrypted_backup_auto_password"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun secPrefs(context: Context) =
        context.getSharedPreferences(SECURITY_PREF_NAME, Context.MODE_PRIVATE)

    fun isFeatureEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FEATURE_ENABLED, true)

    fun setFeatureEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FEATURE_ENABLED, enabled).apply()
    }

    fun getFolderUri(context: Context): String =
        prefs(context).getString(KEY_FOLDER_URI, "") ?: ""

    fun getFolderLabel(context: Context): String =
        prefs(context).getString(KEY_FOLDER_LABEL, "") ?: ""

    fun setFolder(context: Context, uriStr: String, label: String) {
        prefs(context).edit()
            .putString(KEY_FOLDER_URI, uriStr)
            .putString(KEY_FOLDER_LABEL, label)
            .apply()
    }

    fun clearFolder(context: Context) {
        prefs(context).edit()
            .remove(KEY_FOLDER_URI)
            .remove(KEY_FOLDER_LABEL)
            .putBoolean(KEY_AUTO_SYNC, false)
            .apply()
    }

    fun isAutoSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SYNC, false)

    fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SYNC, enabled).apply()
    }

    fun getAutoSyncMode(context: Context): String =
        prefs(context).getString(KEY_AUTO_MODE, "daily") ?: "daily"

    fun setAutoSyncMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_AUTO_MODE, if (mode == "weekly") "weekly" else "daily").apply()
    }

    fun getLastSyncTs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC_TS, 0L)

    fun markSyncNow(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_SYNC_TS, System.currentTimeMillis()).apply()
    }

    fun getLastSyncLabel(context: Context): String {
        val ts = getLastSyncTs(context)
        if (ts <= 0L) return "Abhi tak sync nahi hua"
        val dt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(ts))
        return "Last sync: $dt"
    }

    private const val KS_ALIAS = "salab_backup_pw_key_v1"
    private const val KS_PREFIX = "KS1:"

    private fun getOrCreateKeystoreKey(): javax.crypto.SecretKey? {
        return try {
            val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = ks.getKey(KS_ALIAS, null) as? javax.crypto.SecretKey
            if (existing != null) return existing
            val kg = javax.crypto.KeyGenerator.getInstance(
                android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            kg.init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    KS_ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            kg.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    private fun encryptPwWithKeystore(plain: String): String {
        val key = getOrCreateKeystoreKey() ?: return plain
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            val ivB64 = BackupCrypto.encodeBase64(cipher.iv)
            val ctB64 = BackupCrypto.encodeBase64(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
            "$KS_PREFIX$ivB64:$ctB64"
        } catch (_: Exception) {
            plain
        }
    }

    private fun decryptPwWithKeystore(stored: String): String {
        if (!stored.startsWith(KS_PREFIX)) return stored
        val parts = stored.removePrefix(KS_PREFIX).split(":")
        if (parts.size != 2) return ""
        val key = getOrCreateKeystoreKey() ?: return ""
        return try {
            val iv = BackupCrypto.decodeBase64(parts[0])
            val ct = BackupCrypto.decodeBase64(parts[1])
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun getAutoEncryptPassword(context: Context): String {
        val raw = secPrefs(context).getString(KEY_AUTO_ENCRYPT_PW, "") ?: ""
        if (raw.isBlank()) return ""
        if (!raw.startsWith(KS_PREFIX)) {
            val enc = encryptPwWithKeystore(raw)
            if (enc.startsWith(KS_PREFIX)) {
                secPrefs(context).edit().putString(KEY_AUTO_ENCRYPT_PW, enc).apply()
            }
            return raw
        }
        return decryptPwWithKeystore(raw)
    }

    fun setAutoEncryptPassword(context: Context, password: String) {
        if (password.isBlank()) {
            secPrefs(context).edit().remove(KEY_AUTO_ENCRYPT_PW).apply()
        } else {
            secPrefs(context).edit().putString(KEY_AUTO_ENCRYPT_PW, encryptPwWithKeystore(password)).apply()
        }
    }

    fun isSyncDue(context: Context): Boolean {
        if (!isFeatureEnabled(context) || !isAutoSyncEnabled(context)) return false
        if (getFolderUri(context).isBlank()) return false
        val last = getLastSyncTs(context)
        if (last <= 0L) return true
        val elapsed = System.currentTimeMillis() - last
        val intervalMs = if (getAutoSyncMode(context) == "weekly") {
            7L * 24L * 60L * 60L * 1000L
        } else {
            24L * 60L * 60L * 1000L
        }
        return elapsed >= intervalMs
    }
}

object DriveBackupHelper {

    fun friendlyFolderLabel(uri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val cleaned = docId.substringAfter(":", docId)
                .replace('/', ' ')
                .trim()
            cleaned.ifBlank { uri.lastPathSegment ?: "Selected Folder" }.take(40)
        } catch (_: Exception) {
            uri.lastPathSegment?.take(40) ?: "Selected Folder"
        }
    }

    data class SafSyncResult(val ok: Boolean, val error: String = "")

    fun writeBytesToSafFolderWithDetails(
        context: Context,
        treeUriStr: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        keepLatestAutoCount: Int = 7
    ): SafSyncResult {
        return try {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                mimeType,
                fileName
            ) ?: return SafSyncResult(false, "Folder me file create nahi ho saki (write permission check karein).")
            val stream = context.contentResolver.openOutputStream(createdUri, "w")
                ?: return SafSyncResult(false, "Output stream open nahi hua.")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            pruneOldSafAutoBackups(context, treeUri, docId, keepLatestAutoCount)
            SafSyncResult(true)
        } catch (e: Exception) {
            SafSyncResult(false, e.message ?: "SAF write error")
        }
    }

    private fun pruneOldSafAutoBackups(context: Context, treeUri: Uri, parentDocId: String, keepLatest: Int) {
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val proj = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            val autoDocs = mutableListOf<Triple<String, String, Long>>()
            context.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mod = c.getLong(2)
                    if (name.startsWith("Salab_Auto_") && (name.endsWith(".json") || name.endsWith(".salabenc"))) {
                        autoDocs.add(Triple(id, name, mod))
                    }
                }
            }
            autoDocs.sortedByDescending { it.third }.drop(keepLatest.coerceAtLeast(3)).forEach { (oldId, _, _) ->
                try {
                    val oldUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, oldId)
                    DocumentsContract.deleteDocument(context.contentResolver, oldUri)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    fun writeBytesToSafFolder(
        context: Context,
        treeUriStr: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Boolean = writeBytesToSafFolderWithDetails(context, treeUriStr, fileName, mimeType, bytes).ok

    fun shareEncryptedFile(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        title: String = "Save to Google Drive / Share"
    ): Boolean {
        return try {
            val cacheDir = File(context.cacheDir, "enc_backups").apply { if (!exists()) mkdirs() }
            val outFile = File(cacheDir, fileName)
            outFile.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    suspend fun syncBackupIfDue(
        context: Context,
        buildBackupJson: suspend () -> String?
    ): Boolean {
        if (!DriveBackupPrefs.isSyncDue(context)) return false
        return runFolderSyncNow(context, buildBackupJson)
    }

    suspend fun runFolderSyncNowDetailed(
        context: Context,
        buildBackupJson: suspend () -> String?
    ): SafSyncResult {
        return try {
            val folderUri = DriveBackupPrefs.getFolderUri(context)
            if (folderUri.isBlank()) return SafSyncResult(false, "Sync folder selected nahi hai.")
            val plainJson = buildBackupJson() ?: return SafSyncResult(false, "Backup JSON generate nahi hua.")
            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val savedPw = DriveBackupPrefs.getAutoEncryptPassword(context)
            val (fileName, mime, bytes) = if (savedPw.length >= BackupCrypto.MIN_PASSWORD_LEN) {
                val enc = BackupCrypto.encryptJson(plainJson, savedPw)
                Triple(
                    BackupCrypto.buildEncryptedFileName("Salab_Auto", ts),
                    "application/octet-stream",
                    enc.toByteArray(Charsets.UTF_8)
                )
            } else {
                Triple(
                    "Salab_Auto_$ts.json",
                    "application/json",
                    plainJson.toByteArray(Charsets.UTF_8)
                )
            }
            val res = writeBytesToSafFolderWithDetails(context, folderUri, fileName, mime, bytes)
            if (res.ok) DriveBackupPrefs.markSyncNow(context)
            res
        } catch (e: Exception) {
            SafSyncResult(false, e.message ?: "Sync error")
        }
    }

    suspend fun runFolderSyncNow(
        context: Context,
        buildBackupJson: suspend () -> String?
    ): Boolean = runFolderSyncNowDetailed(context, buildBackupJson).ok
}

@Composable
fun DriveBackupDialog(
    hasFirms: Boolean,
    buildBackupJson: suspend () -> String?,
    onSyncCompleted: () -> Unit,
    onLaunchRestorePicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var folderUri by remember { mutableStateOf(DriveBackupPrefs.getFolderUri(context)) }
    var folderLabel by remember { mutableStateOf(DriveBackupPrefs.getFolderLabel(context)) }
    var autoSync by remember { mutableStateOf(DriveBackupPrefs.isAutoSyncEnabled(context)) }
    var syncMode by remember { mutableStateOf(DriveBackupPrefs.getAutoSyncMode(context)) }
    var lastSyncLbl by remember { mutableStateOf(DriveBackupPrefs.getLastSyncLabel(context)) }
    var savedPw by remember { mutableStateOf(DriveBackupPrefs.getAutoEncryptPassword(context)) }

    var passwordInput by remember { mutableStateOf(savedPw) }
    var confirmInput by remember { mutableStateOf(savedPw) }
    var busy by remember { mutableStateOf(false) }
    var pendingSaveBytes by remember { mutableStateOf<ByteArray?>(null) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (_: Exception) {}
            val lbl = DriveBackupHelper.friendlyFolderLabel(uri)
            DriveBackupPrefs.setFolder(context, uri.toString(), lbl)
            folderUri = uri.toString()
            folderLabel = lbl
            Toast.makeText(context, "Sync folder connected: $lbl", Toast.LENGTH_SHORT).show()
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val bytes = pendingSaveBytes
        pendingSaveBytes = null
        if (uri != null && bytes != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri, "w")?.use { out ->
                            out.write(bytes)
                            out.flush()
                        } != null
                    } catch (_: Exception) {
                        false
                    }
                }
                if (ok) {
                    DriveBackupPrefs.markSyncNow(context)
                    lastSyncLbl = DriveBackupPrefs.getLastSyncLabel(context)
                    onSyncCompleted()
                    Toast.makeText(context, "Encrypted backup saved (${BackupCrypto.formatByteSize(bytes.size.toLong())})!", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "File save nahi ho saki.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun prepareEncryptedBytes(onReady: (String, ByteArray) -> Unit) {
        if (!hasFirms) {
            Toast.makeText(context, "Pehle ek firm add karein.", Toast.LENGTH_SHORT).show()
            return
        }
        val pwErr = BackupCrypto.validatePassword(passwordInput)
        if (pwErr != null) {
            Toast.makeText(context, pwErr, Toast.LENGTH_SHORT).show()
            return
        }
        if (passwordInput != confirmInput) {
            Toast.makeText(context, "Password aur Confirm Password match karein.", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    val json = buildBackupJson() ?: return@withContext null
                    val enc = BackupCrypto.encryptJson(json, passwordInput)
                    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    BackupCrypto.buildEncryptedFileName("Salab_Backup", ts) to enc.toByteArray(Charsets.UTF_8)
                } catch (_: Exception) {
                    null
                }
            }
            busy = false
            if (res == null) {
                Toast.makeText(context, "Encrypted backup generate error.", Toast.LENGTH_LONG).show()
            } else {
                onReady(res.first, res.second)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Encrypted & Cloud Folder Backup", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = SurfaceTonal,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(lastSyncLbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(
                            "AES-256-GCM encrypted (.salabenc) file Google Drive / OneDrive / SD card me seedha save karein — koi Cloud API key zaroori nahi.",
                            fontSize = 11.sp,
                            color = TextMuted
                        )
                    }
                }

                // Password section
                Text("Encryption Password (min 6 chars)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("Backup Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmInput,
                    onValueChange = { confirmInput = it },
                    label = { Text("Confirm Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val err = BackupCrypto.validatePassword(passwordInput)
                            if (err != null) {
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            } else if (passwordInput != confirmInput) {
                                Toast.makeText(context, "Passwords match nahi hue.", Toast.LENGTH_SHORT).show()
                            } else {
                                DriveBackupPrefs.setAutoEncryptPassword(context, passwordInput)
                                savedPw = passwordInput
                                Toast.makeText(context, "Auto-sync password saved (excluded from Android backup).", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (savedPw.isNotBlank()) "Update PW" else "Save Auto PW", fontSize = 11.5.sp)
                    }
                    if (savedPw.isNotBlank()) {
                        TextButton(onClick = {
                            DriveBackupPrefs.setAutoEncryptPassword(context, "")
                            savedPw = ""
                            passwordInput = ""
                            confirmInput = ""
                            Toast.makeText(context, "Saved password cleared.", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Clear", color = SaleRed, fontSize = 12.sp)
                        }
                    }
                }

                // Direct Google Drive / File Save & Share
                Button(
                    enabled = !busy,
                    onClick = {
                        prepareEncryptedBytes { fileName, bytes ->
                            pendingSaveBytes = bytes
                            try {
                                createDocLauncher.launch(fileName)
                            } catch (e: Exception) {
                                pendingSaveBytes = null
                                Toast.makeText(context, "Picker error: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save .salabenc to Drive / Folder", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        prepareEncryptedBytes { fileName, bytes ->
                            if (DriveBackupHelper.shareEncryptedFile(context, fileName, bytes)) {
                                DriveBackupPrefs.markSyncNow(context)
                                lastSyncLbl = DriveBackupPrefs.getLastSyncLabel(context)
                                onSyncCompleted()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share Encrypted File", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }

                HorizontalDivider(color = BorderSubtle, thickness = 0.7.dp)

                // Persisted SAF Auto-Sync Folder
                Text("Auto-Sync Folder (SD / Cloud Sync)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                Text(
                    if (folderUri.isNotBlank()) "Connected: $folderLabel" else "Koi auto-sync folder connected nahi hai.",
                    fontSize = 11.5.sp,
                    color = if (folderUri.isNotBlank()) SuccessGreen else TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            try {
                                folderPicker.launch(null)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Folder picker error: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (folderUri.isNotBlank()) "Change Folder" else "Choose Folder", fontSize = 11.5.sp)
                    }
                    if (folderUri.isNotBlank()) {
                        TextButton(onClick = {
                            DriveBackupPrefs.clearFolder(context)
                            folderUri = ""
                            folderLabel = ""
                            autoSync = false
                        }) {
                            Text("Unlink", color = SaleRed, fontSize = 12.sp)
                        }
                    }
                }

                if (folderUri.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Silent Auto-Sync on Launch", fontSize = 12.5.sp, color = TextDark)
                        Switch(
                            checked = autoSync,
                            onCheckedChange = {
                                autoSync = it
                                DriveBackupPrefs.setAutoSyncEnabled(context, it)
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("daily" to "Daily", "weekly" to "Weekly").forEach { (k, lbl) ->
                            Surface(
                                color = if (syncMode == k) BrandBlueLight else SurfaceTonal,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable {
                                    syncMode = k
                                    DriveBackupPrefs.setAutoSyncMode(context, k)
                                }
                            ) {
                                Text(
                                    lbl,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (syncMode == k) FontWeight.Bold else FontWeight.Normal,
                                    color = if (syncMode == k) BrandBlue else TextDark,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        enabled = !busy && hasFirms,
                        onClick = {
                            busy = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    DriveBackupHelper.runFolderSyncNowDetailed(context, buildBackupJson)
                                }
                                busy = false
                                if (res.ok) {
                                    lastSyncLbl = DriveBackupPrefs.getLastSyncLabel(context)
                                    onSyncCompleted()
                                    Toast.makeText(context, "Folder sync complete!", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Folder sync failed: ${res.error}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (busy) "Syncing..." else "Sync Folder Now", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onLaunchRestorePicker()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore .salabenc / .json Backup", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                Text(
                    "Note: Password bhool jaane par encrypted backup recover nahi ho sakta. Direct Google Drive background REST API ke liye Google Cloud OAuth Client ID + APK SHA-1 alag se setup karna padta hai.",
                    fontSize = 10.5.sp,
                    color = TextMuted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun BackupDecryptPasswordDialog(
    onDecryptAttempt: suspend (String) -> String?,
    onDismiss: () -> Unit
) {
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Decrypt Encrypted Backup", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Yeh file AES-256-GCM se protected hai. Restore karne ke liye password dalein.", fontSize = 12.5.sp, color = TextMuted)
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it; err = "" },
                    label = { Text("Backup Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (err.isNotBlank()) {
                    Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    if (pw.isBlank()) {
                        err = "Password enter karein."
                        return@Button
                    }
                    busy = true
                    scope.launch {
                        val errorMsg = onDecryptAttempt(pw)
                        busy = false
                        if (errorMsg != null) err = errorMsg
                    }
                }
            ) {
                Text(if (busy) "Decrypting..." else "Unlock & Preview")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
