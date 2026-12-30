package com.salab.accounting.features.whatsapp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.ui.theme.*

object WhatsAppPrefs {
    private const val PREF_NAME = "salab_whatsapp_prefs"
    private const val KEY_ENABLED = "whatsapp_reminders_enabled"
    private const val KEY_LANG = "whatsapp_msg_lang"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getLanguage(context: Context): MsgLanguage =
        MsgLanguage.fromId(prefs(context).getString(KEY_LANG, MsgLanguage.HINGLISH.id))

    fun setLanguage(context: Context, lang: MsgLanguage) {
        prefs(context).edit().putString(KEY_LANG, lang.id).apply()
    }
}

object WhatsAppShareHelper {

    fun copyToClipboard(context: Context, message: String, label: String = "Salab Message") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, message))
            Toast.makeText(context, "Message copy ho gaya", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Clipboard unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareGenericText(context: Context, message: String, title: String = "Share Message") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        try {
            context.startActivity(Intent.createChooser(intent, title))
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun sendToWhatsApp(
        context: Context,
        rawPhone: String,
        message: String,
        fallbackChooserTitle: String = "Send Payment Reminder"
    ) {
        val url = ReminderTemplates.buildWhatsAppUrl(rawPhone, message)
        if (url.isNotBlank()) {
            try {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                context.startActivity(viewIntent)
                return
            } catch (_: Exception) {
                // Fall back to generic share sheet
            }
        }
        shareGenericText(context, message, fallbackChooserTitle)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppMessageSheet(
    title: String,
    partyPhone: String,
    buildMessageForLang: (MsgLanguage) -> String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedLang by remember { mutableStateOf(WhatsAppPrefs.getLanguage(context)) }
    var editedText by remember(selectedLang) { mutableStateOf(buildMessageForLang(selectedLang)) }
    val normalizedPhone = remember(partyPhone) { ReminderTemplates.normalizePhoneForWhatsApp(partyPhone) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                    Text(
                        if (normalizedPhone != null) "WhatsApp: +$normalizedPhone" else "No valid phone — chooser khulega",
                        fontSize = 11.5.sp,
                        color = TextMuted
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }

            // Language selector chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MsgLanguage.values().forEach { lang ->
                    FilterChip(
                        selected = selectedLang == lang,
                        onClick = {
                            selectedLang = lang
                            WhatsAppPrefs.setLanguage(context, lang)
                            editedText = buildMessageForLang(lang)
                        },
                        label = {
                            Text(
                                lang.label,
                                fontSize = 12.sp,
                                fontWeight = if (selectedLang == lang) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    )
                }
            }

            OutlinedTextField(
                value = editedText,
                onValueChange = { editedText = it },
                label = { Text("Message Preview (Editable)") },
                minLines = 5,
                maxLines = 10,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { WhatsAppShareHelper.copyToClipboard(context, editedText) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.9.dp, BorderSubtle),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Copy", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = {
                        WhatsAppShareHelper.shareGenericText(context, editedText, title)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.9.dp, BorderSubtle),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Other App", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }

            Button(
                onClick = {
                    WhatsAppShareHelper.sendToWhatsApp(context, partyPhone, editedText, title)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Send on WhatsApp", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}
