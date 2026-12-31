package com.salab.accounting.features.search

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.data.*
import com.salab.accounting.features.flags.BusinessFeatureFlags
import com.salab.accounting.features.flags.FeatureToggleSpec
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.AppStrings
import com.salab.accounting.ui.theme.*
import java.util.Locale

object GlobalSearchPrefs {
    private const val PREF_NAME = "salab_global_search_prefs"
    private const val KEY_RECENTS = "recent_queries"
    private const val MAX_RECENTS = 8

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getRecents(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_RECENTS, "") ?: ""
        return raw.split("\u001F").map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_RECENTS)
    }

    fun addRecent(context: Context, query: String) {
        val clean = query.trim().take(48)
        if (clean.length < 2) return
        val cur = getRecents(context).filterNot { it.equals(clean, ignoreCase = true) }
        val next = (listOf(clean) + cur).take(MAX_RECENTS)
        prefs(context).edit().putString(KEY_RECENTS, next.joinToString("\u001F")).apply()
    }

    fun clearRecents(context: Context) {
        prefs(context).edit().remove(KEY_RECENTS).apply()
    }
}

private fun resultIcon(type: GlobalEntityType): ImageVector = when (type) {
    GlobalEntityType.PARTY -> Icons.Default.Person
    GlobalEntityType.ITEM -> Icons.Default.Inventory2
    GlobalEntityType.TXN -> Icons.Default.Receipt
    GlobalEntityType.BANK -> Icons.Default.AccountBalance
    GlobalEntityType.CHEQUE -> Icons.Default.CreditCard
    GlobalEntityType.LOAN -> Icons.Default.Percent
    GlobalEntityType.ASSET -> Icons.Default.Business
    GlobalEntityType.GODOWN -> Icons.Default.Warehouse
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchSheet(
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    includeItems: Boolean = true,
    hidePurchaseCost: Boolean = false,
    hideBankCash: Boolean = false,
    lockSettings: Boolean = false,
    onSelectResult: (GlobalSearchResult) -> Unit,
    onOpenFeatureHub: () -> Unit,
    onFeatureToggled: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val focusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SearchResultKind.ALL) }
    var recents by remember { mutableStateOf(GlobalSearchPrefs.getRecents(context)) }
    var featureTick by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    val pInputs = remember(parties) {
        parties.map { SearchPartyInput(it.id, it.name, it.phone, it.gstin, it.groupName, it.state, it.addr, it.bal) }
    }
    val iInputs = remember(items) {
        items.map { SearchItemInput(it.id, it.name, it.type, it.code, it.hsn, it.unit, it.saleRate, it.wholeRate, it.purchRate, it.stock) }
    }
    val tInputs = remember(txns) {
        txns.map { SearchTxnInput(it.id, it.type, it.no, it.date, it.partyName, it.total, it.balDue, it.payMode, it.bankName, it.transport, it.note) }
    }
    val bInputs = remember(banks) { banks.map { SearchBankInput(it.id, it.name, it.ac, it.ifsc) } }
    val cInputs = remember(cheques) { cheques.map { SearchChequeInput(it.id, it.partyName, it.bankName, it.chequeNo, it.amount, it.date, it.status) } }
    val lInputs = remember(loans) { loans.map { SearchLoanInput(it.id, it.title, it.lender, it.balance) } }
    val aInputs = remember(assets) { assets.map { SearchAssetInput(it.id, it.name, it.category, it.value) } }
    val gInputs = remember(godowns) { godowns.map { SearchGodownInput(it.id, it.name, it.location) } }

    val hits = remember(query, filter, pInputs, iInputs, tInputs, bInputs, cInputs, lInputs, aInputs, gInputs, includeItems, hidePurchaseCost, hideBankCash) {
        GlobalSearchEngine.search(
            query = query,
            filter = filter,
            parties = pInputs,
            items = iInputs,
            txns = tInputs,
            banks = bInputs,
            cheques = cInputs,
            loans = lInputs,
            assets = aInputs,
            godowns = gInputs,
            curSym = curSym,
            includeItems = includeItems,
            hidePurchaseCost = hidePurchaseCost,
            hideBankCash = hideBankCash
        )
    }

    // Search-to-Enable matching features (only in Owner mode when settings aren't locked)
    val matchingFeatures: List<FeatureToggleSpec> = remember(query, lockSettings, featureTick) {
        val q = query.trim().lowercase(Locale.US)
        if (lockSettings || q.length < 2) emptyList()
        else BusinessFeatureFlags.ALL_FEATURES.filter { spec ->
            spec.title.lowercase(Locale.US).contains(q) ||
                spec.description.lowercase(Locale.US).contains(q) ||
                spec.id.lowercase(Locale.US).contains(q)
        }.take(4)
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            cursorBrush = SolidColor(primaryTone),
                            textStyle = TextStyle(color = TextDark, fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (query.isEmpty()) {
                                        Text(
                                            AppStrings.globalSearchHint,
                                            color = TextMuted,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                        )
                    },
                    actions = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted)
                            }
                        }
                    }
                )
                // Filter chips strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchResultKind.values().forEach { k ->
                        FilterChip(
                            selected = filter == k,
                            onClick = { filter = k },
                            label = { Text(k.label, fontSize = 11.5.sp) }
                        )
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (query.isBlank()) {
                if (recents.isNotEmpty()) {
                    item(key = "recent_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent Searches", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                            TextButton(onClick = {
                                GlobalSearchPrefs.clearRecents(context)
                                recents = emptyList()
                            }) { Text("Clear", fontSize = 11.5.sp, color = SaleRed) }
                        }
                    }
                    item(key = "recent_chips") {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recents.forEach { r ->
                                AssistChip(
                                    onClick = { query = r },
                                    leadingIcon = { Icon(Icons.Default.History, null, modifier = Modifier.size(15.dp)) },
                                    label = { Text(r, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
                item(key = "search_tips") {
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.8.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Ek jagah se sab dhoondhein", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                            Text(
                                "• Bill No. (e.g. INV-101) ya exact amount (e.g. 12500)\n• Phone number, Party GSTIN, Vehicle / Bilty no.\n• Item Code / Barcode / HSN\n• Bank, Cheque no., Loan, Godown\n• Feature name (e.g. POS, Expiry, IMEI, Thermal)",
                                fontSize = 11.5.sp,
                                color = TextMuted,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            } else {
                // Search-to-Enable feature matches (zero dead ends!)
                if (matchingFeatures.isNotEmpty()) {
                    item(key = "feat_hdr") {
                        Text("Matching Features & Modules", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    }
                    items(matchingFeatures, key = { "feat_${it.id}" }) { spec ->
                        val isOn = remember(spec.id, featureTick) {
                            spec.isAvailableNow && BusinessFeatureFlags.isEnabled(context, spec.id)
                        }
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, primaryTone.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = null, tint = primaryTone, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(spec.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (!spec.isAvailableNow) "Upcoming • ${spec.targetPhase}" else if (isOn) "Currently ON" else "Currently OFF • Tap to turn ON",
                                        fontSize = 10.5.sp,
                                        color = TextMuted
                                    )
                                }
                                if (spec.isAvailableNow) {
                                    TextButton(onClick = {
                                        BusinessFeatureFlags.setEnabled(context, spec.id, !isOn, markCustom = true)
                                        featureTick += 1
                                        onFeatureToggled()
                                    }) {
                                        Text(if (isOn) "OFF" else "Turn ON", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                } else {
                                    TextButton(onClick = onOpenFeatureHub) {
                                        Text("Modules", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                if (hits.isEmpty() && matchingFeatures.isEmpty()) {
                    item(key = "empty_search") {
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.8.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text("Koi result \"$query\" se match nahi hua.", color = TextMuted, fontSize = 13.5.sp)
                            }
                        }
                    }
                } else if (hits.isNotEmpty()) {
                    item(key = "hits_count") {
                        Text("${hits.size} result(s) found", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    }
                    items(hits, key = { "${it.entityType.name}_${it.id}" }) { hit ->
                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.8.dp, BorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    GlobalSearchPrefs.addRecent(context, query)
                                    onSelectResult(hit)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(primarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(resultIcon(hit.entityType), contentDescription = null, tint = primaryTone, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(11.dp))
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(hit.title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(hit.subtitle, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (hit.amountText.isNotBlank()) {
                                        Text(hit.amountText, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1)
                                    }
                                    Surface(color = SurfaceTonal, shape = RoundedCornerShape(6.dp), border = BorderStroke(0.6.dp, BorderSubtle)) {
                                        Text(hit.badge, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = TextMuted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
