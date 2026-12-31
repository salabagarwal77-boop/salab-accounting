package com.salab.accounting.features.thermalprint

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.features.upi.UpiQrGenerator
import com.salab.accounting.features.upi.UpiQrPdfRenderer
import com.salab.accounting.features.upi.UpiQrPrefs
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.formatDisplayDateSlash
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class PairedPrinterInfo(
    val name: String,
    val address: String
)

object ThermalPrintPrefs {
    private const val PREF_NAME = "salab_bt_thermal_prefs"
    private const val KEY_ENABLED = "bt_thermal_enabled"
    private const val KEY_ADDR = "bt_printer_address"
    private const val KEY_NAME = "bt_printer_name"
    private const val KEY_WIDTH = "bt_paper_width"
    private const val KEY_AUTO_CUT = "bt_auto_cut"
    private const val KEY_PRINT_QR = "bt_print_upi_qr"
    private const val KEY_COPIES = "bt_print_copies"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isFeatureEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setFeatureEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getSavedAddress(context: Context): String =
        prefs(context).getString(KEY_ADDR, "") ?: ""

    fun getSavedName(context: Context): String =
        prefs(context).getString(KEY_NAME, "") ?: ""

    fun savePrinter(context: Context, name: String, address: String) {
        prefs(context).edit()
            .putString(KEY_NAME, name.trim())
            .putString(KEY_ADDR, address.trim())
            .putBoolean(KEY_ENABLED, true)
            .apply()
    }

    fun clearPrinter(context: Context) {
        prefs(context).edit()
            .remove(KEY_NAME)
            .remove(KEY_ADDR)
            .apply()
    }

    fun getPaperWidth(context: Context): ThermalPaperWidth {
        val fallback = AppPrefs.getInvoicePrintSettings(context).thermalPaperWidth
        return ThermalPaperWidth.fromId(prefs(context).getString(KEY_WIDTH, fallback))
    }

    fun setPaperWidth(context: Context, width: ThermalPaperWidth) {
        prefs(context).edit().putString(KEY_WIDTH, width.id).apply()
    }

    fun isAutoCutEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CUT, true)

    fun setAutoCutEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CUT, enabled).apply()
    }

    fun isUpiQrEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PRINT_QR, true)

    fun setUpiQrEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PRINT_QR, enabled).apply()
    }

    fun getCopies(context: Context): Int =
        prefs(context).getInt(KEY_COPIES, 1).coerceIn(1, 3)

    fun setCopies(context: Context, copies: Int) {
        prefs(context).edit().putInt(KEY_COPIES, copies.coerceIn(1, 3)).apply()
    }
}

sealed class ThermalPrintResult {
    data class Success(val message: String) : ThermalPrintResult()
    data class Failure(val message: String) : ThermalPrintResult()
}

object EscPosBluetoothPrinter {

    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b00fb")

    private fun bluetoothAdapter(context: Context): BluetoothAdapter? {
        return try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        }
    }

    fun hasConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isBluetoothAvailable(context: Context): Boolean = bluetoothAdapter(context) != null

    @SuppressLint("MissingPermission")
    fun isBluetoothEnabled(context: Context): Boolean {
        val adapter = bluetoothAdapter(context) ?: return false
        return try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun listPairedPrinters(context: Context): List<PairedPrinterInfo> {
        if (!hasConnectPermission(context)) return emptyList()
        val adapter = bluetoothAdapter(context) ?: return emptyList()
        return try {
            adapter.bondedDevices
                ?.map { dev ->
                    PairedPrinterInfo(
                        name = dev.name?.takeIf { it.isNotBlank() } ?: "BT Device",
                        address = dev.address.orEmpty()
                    )
                }
                ?.filter { it.address.isNotBlank() }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun printRawBytes(
        context: Context,
        deviceAddress: String,
        payload: ByteArray,
        copies: Int = 1
    ): ThermalPrintResult {
        if (deviceAddress.isBlank()) {
            return ThermalPrintResult.Failure("Pehle Bluetooth thermal printer select karein.")
        }
        if (!hasConnectPermission(context)) {
            return ThermalPrintResult.Failure("Bluetooth permission allow karein.")
        }
        val adapter = bluetoothAdapter(context)
            ?: return ThermalPrintResult.Failure("Is phone me Bluetooth support nahi hai.")
        if (!isBluetoothEnabled(context)) {
            return ThermalPrintResult.Failure("Pehle phone ka Bluetooth ON karein.")
        }
        var socket: BluetoothSocket? = null
        return try {
            val device: BluetoothDevice = adapter.getRemoteDevice(deviceAddress)
            try { adapter.cancelDiscovery() } catch (_: Exception) {}
            socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            socket.connect()
            val out = socket.outputStream
            val safeCopies = copies.coerceIn(1, 3)
            repeat(safeCopies) {
                var offset = 0
                val chunk = 512
                while (offset < payload.size) {
                    val end = (offset + chunk).coerceAtMost(payload.size)
                    out.write(payload, offset, end - offset)
                    offset = end
                }
                out.flush()
                if (safeCopies > 1) Thread.sleep(150L)
            }
            Thread.sleep(250L) // Give budget printers time to drain buffer before close
            ThermalPrintResult.Success("Thermal receipt printed!")
        } catch (se: SecurityException) {
            ThermalPrintResult.Failure("Bluetooth permission error: ${se.message ?: "denied"}")
        } catch (e: Exception) {
            ThermalPrintResult.Failure("Print failed: ${e.message ?: "Printer busy/offline"}")
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    fun buildThermalReceiptDataFromTxn(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity?,
        printingBank: BankEntity?
    ): ThermalReceiptData {
        val gs = AppPrefs.getGeneralSettings(context)
        val ps = AppPrefs.getInvoicePrintSettings(context)
        val ts = AppPrefs.getTransactionSettings(context)
        val taxCfg = AppPrefs.getTaxGstSettings(context)
        val meta = parseTxnMeta(txn.note, "")
        val lines = AccountingEngine.safeParseBillLines(txn.itemsJson)
        val taxBd = AccountingEngine.effectiveBillTaxBreakdown(txn)
        val hideAmt = txn.type == "Delivery Challan" && !gs.printAmountOnChallan

        val bName = printingBank?.name?.takeIf { it.isNotBlank() } ?: firm.bank
        val bAc = printingBank?.ac?.takeIf { it.isNotBlank() } ?: firm.ac
        val bankLine = if (ps.thermalPrintBank && (bName.isNotBlank() || bAc.isNotBlank())) {
            "$bName | A/C: ${bAc.ifBlank { "-" }}"
        } else ""

        val qrUri = if (ThermalPrintPrefs.isUpiQrEnabled(context) && UpiQrPrefs.isEnabled(context) && UpiQrGenerator.isValidUpiId(firm.upi) && !hideAmt) {
            val qrAmt = UpiQrPdfRenderer.resolveInvoiceQrAmount(
                txnType = txn.type,
                txnTotal = txn.total,
                balDue = txn.balDue,
                useBalanceDue = UpiQrPrefs.useBalanceDueForQr(context),
                showOnPaidBills = UpiQrPrefs.showOnPaidBills(context)
            )
            if (qrAmt != null) {
                UpiQrGenerator.buildUpiUri(
                    upiId = firm.upi,
                    payeeName = firm.name,
                    amount = qrAmt,
                    note = "${txn.type.take(8)} ${txn.no}".trim()
                )
            } else ""
        } else ""

        return ThermalReceiptData(
            firmName = firm.name,
            address = if (ps.thermalPrintAddress) firm.addr else "",
            phone = if (ps.thermalPrintPhone) firm.phone else "",
            gstin = if (ps.thermalPrintGstin) firm.gstin else "",
            title = if (taxCfg.compositeScheme && txn.type == "Sale") "BILL OF SUPPLY" else txn.type.uppercase(),
            billNo = txn.no,
            dateDisplay = formatDisplayDateSlash(txn.date),
            partyName = party?.name ?: txn.partyName,
            partyPhone = party?.phone.orEmpty(),
            lines = lines.map { bl ->
                ThermalReceiptLine(
                    name = bl.name,
                    qty = bl.qty,
                    unit = bl.unit,
                    rate = bl.rate,
                    total = bl.total,
                    freeQty = bl.freeQty,
                    variantName = bl.variantName
                )
            },
            subtotal = taxBd.grossLinesTotal,
            taxAmount = if (taxCfg.gstEnabled && !taxCfg.compositeScheme) taxBd.netTax else 0.0,
            isInterState = txn.isInterState,
            discountAmount = meta.billDiscAmt,
            extraCharge = txn.extraCharge,
            extraChargeLabel = meta.extraChargeLabel.ifBlank { ts.additionalChargeLabel.ifBlank { "Charges" } },
            roundOff = txn.roundOff,
            grandTotal = txn.total,
            paidAmount = txn.paidAmt,
            balanceDue = txn.balDue,
            payMode = AccountingEngine.formatPayModeDisplay(txn, "Rs.", includeBankName = false),
            bankLine = bankLine,
            upiId = if (ps.thermalPrintBank) firm.upi else "",
            upiQrPayload = qrUri,
            termsText = if (ps.thermalPrintTerms) ts.termsText else "",
            footerText = ps.thermalFooterText.ifBlank { "Thank You! Visit Again" },
            hideAmounts = hideAmt
        )
    }

    fun printTxn(
        context: Context,
        firm: FirmEntity,
        txn: TxnEntity,
        party: PartyEntity?,
        printingBank: BankEntity?
    ): ThermalPrintResult {
        val addr = ThermalPrintPrefs.getSavedAddress(context)
        if (addr.isBlank()) {
            return ThermalPrintResult.Failure("No paired Bluetooth printer saved. Settings -> Invoice Print -> Thermal me select karein.")
        }
        val width = ThermalPrintPrefs.getPaperWidth(context)
        val autoCut = ThermalPrintPrefs.isAutoCutEnabled(context)
        val includeQr = ThermalPrintPrefs.isUpiQrEnabled(context)
        val copies = ThermalPrintPrefs.getCopies(context)
        val data = buildThermalReceiptDataFromTxn(context, firm, txn, party, printingBank)
        val bytes = EscPosCommandBuilder.buildReceiptBytes(data, width = width, autoCut = autoCut, includeUpiQr = includeQr)
        return printRawBytes(context, addr, bytes, copies = copies)
    }
}

@Composable
fun BluetoothPrinterPickerDialog(
    firmName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPerm by remember { mutableStateOf(EscPosBluetoothPrinter.hasConnectPermission(context)) }
    var devices by remember { mutableStateOf(if (hasPerm) EscPosBluetoothPrinter.listPairedPrinters(context) else emptyList()) }
    var savedAddr by remember { mutableStateOf(ThermalPrintPrefs.getSavedAddress(context)) }
    var savedName by remember { mutableStateOf(ThermalPrintPrefs.getSavedName(context)) }
    var paperWidth by remember { mutableStateOf(ThermalPrintPrefs.getPaperWidth(context)) }
    var autoCut by remember { mutableStateOf(ThermalPrintPrefs.isAutoCutEnabled(context)) }
    var printQr by remember { mutableStateOf(ThermalPrintPrefs.isUpiQrEnabled(context)) }
    var copies by remember { mutableStateOf(ThermalPrintPrefs.getCopies(context)) }
    var busy by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
        if (granted) {
            devices = EscPosBluetoothPrinter.listPairedPrinters(context)
        } else {
            Toast.makeText(context, "Bluetooth permission zaroori hai paired printers dikhane ke liye.", Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Bluetooth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Bluetooth Thermal Printer", fontWeight = FontWeight.Bold, color = TextDark)
            }
        },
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
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (savedAddr.isNotBlank()) "Saved: $savedName ($savedAddr)" else "Koi printer select nahi hua hai",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (savedAddr.isNotBlank()) SuccessGreen else TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("Paper: ${paperWidth.label} • Copies: $copies", fontSize = 10.5.sp, color = TextMuted)
                    }
                }

                // Paper Width
                Text("Paper Width", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThermalPaperWidth.values().forEach { w ->
                        FilterChip(
                            selected = paperWidth == w,
                            onClick = {
                                paperWidth = w
                                ThermalPrintPrefs.setPaperWidth(context, w)
                            },
                            label = { Text(w.label, fontSize = 11.5.sp) }
                        )
                    }
                }

                // Toggles
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto Paper Cut", fontSize = 12.5.sp, color = TextDark)
                    Switch(checked = autoCut, onCheckedChange = { autoCut = it; ThermalPrintPrefs.setAutoCutEnabled(context, it) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Print Native UPI QR", fontSize = 12.5.sp, color = TextDark)
                    Switch(checked = printQr, onCheckedChange = { printQr = it; ThermalPrintPrefs.setUpiQrEnabled(context, it) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Copies per print", fontSize = 12.5.sp, color = TextDark)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3).forEach { c ->
                            FilterChip(
                                selected = copies == c,
                                onClick = { copies = c; ThermalPrintPrefs.setCopies(context, c) },
                                label = { Text("$c", fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle, thickness = 0.7.dp)

                // Paired Devices
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Paired Printers", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                    TextButton(onClick = {
                        if (!hasPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        } else {
                            devices = EscPosBluetoothPrinter.listPairedPrinters(context)
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh", fontSize = 11.5.sp)
                    }
                }

                if (!hasPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Button(onClick = { permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow Bluetooth Permission", fontSize = 12.sp)
                    }
                } else if (devices.isEmpty()) {
                    Text(
                        "Koi paired Bluetooth device nahi mila. Phone ki Bluetooth settings me printer pair karke Refresh dabaein.",
                        fontSize = 11.5.sp,
                        color = TextMuted
                    )
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            } catch (_: Exception) {}
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Bluetooth Settings", fontSize = 12.sp)
                    }
                } else {
                    devices.forEach { dev ->
                        val selected = dev.address == savedAddr
                        Surface(
                            color = if (selected) BrandBlueLight else SurfaceTonal,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(if (selected) 1.dp else 0.7.dp, if (selected) BrandBlue else BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    ThermalPrintPrefs.savePrinter(context, dev.name, dev.address)
                                    savedName = dev.name
                                    savedAddr = dev.address
                                    Toast.makeText(context, "Printer saved: ${dev.name}", Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, tint = if (selected) BrandBlue else TextMuted, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dev.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(dev.address, fontSize = 10.5.sp, color = TextMuted)
                                }
                                if (selected) {
                                    Icon(Icons.Default.Check, contentDescription = "Selected", tint = BrandBlue, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                if (savedAddr.isNotBlank()) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    val testBytes = EscPosCommandBuilder.buildTestPrintBytes(firmName, paperWidth, autoCut)
                                    EscPosBluetoothPrinter.printRawBytes(context, savedAddr, testBytes, copies = 1)
                                }
                                busy = false
                                when (res) {
                                    is ThermalPrintResult.Success -> Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                    is ThermalPrintResult.Failure -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "Printing..." else "Test Print Slip", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
