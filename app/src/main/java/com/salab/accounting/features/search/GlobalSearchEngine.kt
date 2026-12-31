package com.salab.accounting.features.search

import java.util.Locale
import kotlin.math.abs

enum class SearchResultKind(val id: String, val label: String) {
    ALL("all", "All"),
    TXN("txn", "Bills"),
    PARTY("party", "Parties"),
    ITEM("item", "Items"),
    DESK("desk", "Desk")
}

data class SearchPartyInput(
    val id: Long,
    val name: String,
    val phone: String = "",
    val gstin: String = "",
    val groupName: String = "",
    val state: String = "",
    val addr: String = "",
    val balance: Double = 0.0
)

data class SearchItemInput(
    val id: Long,
    val name: String,
    val type: String = "Goods",
    val code: String = "",
    val hsn: String = "",
    val unit: String = "",
    val saleRate: Double = 0.0,
    val wholeRate: Double = 0.0,
    val purchRate: Double = 0.0,
    val stock: Double = 0.0
)

data class SearchTxnInput(
    val id: Long,
    val type: String,
    val no: String = "",
    val date: String = "",
    val partyName: String = "",
    val total: Double = 0.0,
    val balDue: Double = 0.0,
    val payMode: String = "",
    val bankName: String = "",
    val transport: String = "",
    val note: String = ""
)

data class SearchBankInput(
    val id: Long,
    val name: String,
    val ac: String = "",
    val ifsc: String = ""
)

data class SearchChequeInput(
    val id: Long,
    val partyName: String,
    val bankName: String = "",
    val chequeNo: String = "",
    val amount: Double = 0.0,
    val date: String = "",
    val status: String = ""
)

data class SearchLoanInput(
    val id: Long,
    val title: String,
    val lender: String = "",
    val balance: Double = 0.0
)

data class SearchAssetInput(
    val id: Long,
    val name: String,
    val category: String = "",
    val value: Double = 0.0
)

data class SearchGodownInput(
    val id: Long,
    val name: String,
    val location: String = ""
)

enum class GlobalEntityType {
    PARTY, ITEM, TXN, BANK, CHEQUE, LOAN, ASSET, GODOWN
}

data class GlobalSearchResult(
    val entityType: GlobalEntityType,
    val id: Long,
    val title: String,
    val subtitle: String,
    val amountText: String,
    val badge: String,
    val score: Int
)

/**
 * Pure-JVM universal search engine across Parties, Items, Transactions (bill no., party, phone, GSTIN,
 * vehicle/transport, e-Way/PO, exact/partial amount), Banks, Cheques, Loans, Assets, and Godowns.
 */
object GlobalSearchEngine {

    private val INTERNAL_B64_TAG_RE = Regex("\\[(USED|MATS|EX|ASSET_SNAP|GDN_XFER|STK_ADJ|GDN|VAR|BANK):[^\\]]*]")

    private fun fmtCompactAmt(curSym: String, v: Double): String {
        if (!v.isFinite()) return "$curSym 0"
        val a = abs(v)
        val num = if (a % 1.0 == 0.0) "%.0f".format(Locale.US, a) else "%.2f".format(Locale.US, a)
        return "$curSym $num"
    }

    private fun normalizeNumericToken(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("₹")
            .removePrefix("Rs.")
            .removePrefix("Rs")
            .replace(",", "")
            .trim()
        return if (cleaned.isNotEmpty() && cleaned.all { it.isDigit() || it == '.' }) cleaned else ""
    }

    private fun scoreFieldMatch(field: String, qLower: String, exactWeight: Int, prefixWeight: Int, containsWeight: Int): Int {
        if (field.isBlank()) return 0
        val f = field.trim().lowercase(Locale.US)
        return when {
            f == qLower -> exactWeight
            f.startsWith(qLower) -> prefixWeight
            f.contains(qLower) -> containsWeight
            else -> 0
        }
    }

    private fun matchesAmount(value: Double, numQuery: String): Int {
        if (numQuery.isEmpty() || !value.isFinite()) return 0
        val a = abs(value)
        val twoDec = "%.2f".format(Locale.US, a)
        val intStr = "%.0f".format(Locale.US, a)
        return when {
            intStr == numQuery || twoDec == numQuery -> 95
            intStr.startsWith(numQuery) || twoDec.startsWith(numQuery) -> 60
            numQuery.length >= 3 && (intStr.contains(numQuery) || twoDec.contains(numQuery)) -> 35
            else -> 0
        }
    }

    fun search(
        query: String,
        filter: SearchResultKind = SearchResultKind.ALL,
        parties: List<SearchPartyInput> = emptyList(),
        items: List<SearchItemInput> = emptyList(),
        txns: List<SearchTxnInput> = emptyList(),
        banks: List<SearchBankInput> = emptyList(),
        cheques: List<SearchChequeInput> = emptyList(),
        loans: List<SearchLoanInput> = emptyList(),
        assets: List<SearchAssetInput> = emptyList(),
        godowns: List<SearchGodownInput> = emptyList(),
        curSym: String = "₹",
        includeItems: Boolean = true,
        hidePurchaseCost: Boolean = false,
        hideBankCash: Boolean = false,
        maxResults: Int = 80
    ): List<GlobalSearchResult> {
        val qRaw = query.trim()
        if (qRaw.isEmpty()) return emptyList()
        val qLower = qRaw.lowercase(Locale.US)
        val qCompact = qLower.replace(" ", "").replace("-", "")
        val numQuery = normalizeNumericToken(qRaw)
        val results = ArrayList<GlobalSearchResult>(32)

        // 1. PARTIES
        if (filter == SearchResultKind.ALL || filter == SearchResultKind.PARTY) {
            for (p in parties) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(p.name, qLower, 120, 95, 70))
                val phoneDigits = p.phone.filter { it.isDigit() }
                if (qCompact.length >= 3 && qCompact.all { it.isDigit() } && phoneDigits.contains(qCompact)) {
                    sc = maxOf(sc, if (phoneDigits.endsWith(qCompact)) 110 else 85)
                }
                sc = maxOf(sc, scoreFieldMatch(p.gstin, qLower, 115, 92, 75))
                sc = maxOf(sc, scoreFieldMatch(p.groupName, qLower, 65, 55, 42))
                sc = maxOf(sc, scoreFieldMatch(p.state, qLower, 50, 42, 32))
                sc = maxOf(sc, scoreFieldMatch(p.addr, qLower, 48, 40, 30))
                if (numQuery.length >= 2) {
                    sc = maxOf(sc, matchesAmount(p.balance, numQuery).let { if (it > 0) it - 15 else 0 })
                }
                if (sc > 0) {
                    val sub = buildList {
                        if (p.phone.isNotBlank()) add(p.phone)
                        if (p.gstin.isNotBlank()) add(p.gstin)
                        if (isEmpty() && p.groupName.isNotBlank()) add(p.groupName)
                        if (isEmpty() && p.state.isNotBlank()) add(p.state)
                    }.joinToString(" • ").ifBlank { "Party" }
                    val amt = when {
                        p.balance > 0.005 -> fmtCompactAmt(curSym, p.balance)
                        p.balance < -0.005 -> "-${fmtCompactAmt(curSym, p.balance)}"
                        else -> "$curSym 0"
                    }
                    val badge = when {
                        p.balance > 0.005 -> "To Get"
                        p.balance < -0.005 -> "To Give"
                        else -> "Party"
                    }
                    results.add(GlobalSearchResult(GlobalEntityType.PARTY, p.id, p.name, sub, amt, badge, sc))
                }
            }
        }

        // 2. ITEMS
        if (includeItems && (filter == SearchResultKind.ALL || filter == SearchResultKind.ITEM)) {
            for (itm in items) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(itm.name, qLower, 120, 95, 70))
                sc = maxOf(sc, scoreFieldMatch(itm.code, qLower, 118, 92, 74))
                sc = maxOf(sc, scoreFieldMatch(itm.hsn, qLower, 108, 88, 68))
                sc = maxOf(sc, scoreFieldMatch(itm.unit, qLower, 45, 38, 25))
                if (numQuery.length >= 2) {
                    sc = maxOf(sc, matchesAmount(itm.saleRate, numQuery).let { if (it > 0) it - 20 else 0 })
                    sc = maxOf(sc, matchesAmount(itm.wholeRate, numQuery).let { if (it > 0) it - 22 else 0 })
                    if (!hidePurchaseCost) {
                        sc = maxOf(sc, matchesAmount(itm.purchRate, numQuery).let { if (it > 0) it - 24 else 0 })
                    }
                }
                if (sc > 0) {
                    val sub = buildList {
                        if (itm.code.isNotBlank()) add("Code: ${itm.code}")
                        if (itm.hsn.isNotBlank()) add("HSN: ${itm.hsn}")
                        if (!itm.type.equals("Service", true)) {
                            val stkStr = if (itm.stock % 1.0 == 0.0) "%.0f".format(Locale.US, itm.stock) else "%.2f".format(Locale.US, itm.stock)
                            add("Stk: $stkStr ${itm.unit}".trim())
                        }
                    }.joinToString(" • ").ifBlank { itm.type }
                    val rateLabel = if (itm.saleRate > 0.0) fmtCompactAmt(curSym, itm.saleRate) else "-"
                    results.add(GlobalSearchResult(GlobalEntityType.ITEM, itm.id, itm.name, sub, rateLabel, itm.type, sc))
                }
            }
        }

        // 3. TRANSACTIONS (Bill No, Party, Type, Date, Amount, Transport/Vehicle, Plain Note Tags like EWAY/PONO/PGSTIN)
        if (filter == SearchResultKind.ALL || filter == SearchResultKind.TXN) {
            for (t in txns) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(t.no, qLower, 125, 100, 80))
                if (qCompact.isNotEmpty() && t.no.lowercase(Locale.US).replace("-", "").replace(" ", "").contains(qCompact)) {
                    sc = maxOf(sc, 78)
                }
                sc = maxOf(sc, scoreFieldMatch(t.partyName, qLower, 96, 82, 62))
                sc = maxOf(sc, scoreFieldMatch(t.type, qLower, 72, 62, 48))
                sc = maxOf(sc, scoreFieldMatch(t.date, qLower, 88, 72, 55))
                sc = maxOf(sc, scoreFieldMatch(t.transport, qLower, 92, 80, 68))
                sc = maxOf(sc, scoreFieldMatch(t.payMode, qLower, 55, 45, 35))
                sc = maxOf(sc, scoreFieldMatch(t.bankName, qLower, 60, 50, 40))

                // Search sanitized note (keeps EWAY, PONO, PGSTIN, BNAME, user text; drops large base64 tags)
                val searchableNote = t.note.replace(INTERNAL_B64_TAG_RE, " ")
                if (searchableNote.lowercase(Locale.US).contains(qLower)) {
                    sc = maxOf(sc, 66)
                }
                if (numQuery.length >= 2) {
                    sc = maxOf(sc, matchesAmount(t.total, numQuery))
                    if (t.balDue > 0.005) {
                        sc = maxOf(sc, matchesAmount(t.balDue, numQuery).let { if (it > 0) it - 12 else 0 })
                    }
                }
                if (sc > 0) {
                    val noPart = if (t.no.isNotBlank()) "#${t.no}" else ""
                    val sub = buildList {
                        add("${t.type} $noPart".trim())
                        if (t.date.isNotBlank()) add(t.date)
                        if (t.transport.isNotBlank() && t.transport.lowercase(Locale.US).contains(qLower)) {
                            add(t.transport.take(28))
                        }
                    }.joinToString(" • ")
                    val badge = if (t.balDue > 0.005) "Due ${fmtCompactAmt(curSym, t.balDue)}" else t.payMode.ifBlank { t.type }
                    results.add(
                        GlobalSearchResult(
                            entityType = GlobalEntityType.TXN,
                            id = t.id,
                            title = t.partyName.ifBlank { t.type },
                            subtitle = sub,
                            amountText = fmtCompactAmt(curSym, t.total),
                            badge = badge,
                            score = sc
                        )
                    )
                }
            }
        }

        // 4. DESK (Banks, Cheques, Loans, Assets, Godowns)
        if (filter == SearchResultKind.ALL || filter == SearchResultKind.DESK) {
            if (!hideBankCash) {
                for (b in banks) {
                    var sc = 0
                    sc = maxOf(sc, scoreFieldMatch(b.name, qLower, 95, 78, 58))
                    sc = maxOf(sc, scoreFieldMatch(b.ac, qLower, 105, 85, 68))
                    sc = maxOf(sc, scoreFieldMatch(b.ifsc, qLower, 100, 82, 65))
                    if (sc > 0) {
                        val sub = listOfNotNull(
                            b.ac.takeIf { it.isNotBlank() }?.let { "A/C: $it" },
                            b.ifsc.takeIf { it.isNotBlank() }?.let { "IFSC: $it" }
                        ).joinToString(" • ").ifBlank { "Bank Account" }
                        results.add(GlobalSearchResult(GlobalEntityType.BANK, b.id, b.name, sub, "", "Bank", sc))
                    }
                }
                for (l in loans) {
                    var sc = 0
                    sc = maxOf(sc, scoreFieldMatch(l.title, qLower, 88, 72, 54))
                    sc = maxOf(sc, scoreFieldMatch(l.lender, qLower, 82, 68, 50))
                    if (numQuery.length >= 2) {
                        sc = maxOf(sc, matchesAmount(l.balance, numQuery).let { if (it > 0) it - 18 else 0 })
                    }
                    if (sc > 0) {
                        results.add(
                            GlobalSearchResult(
                                GlobalEntityType.LOAN, l.id, l.title,
                                l.lender.ifBlank { "Loan Account" },
                                fmtCompactAmt(curSym, l.balance), "Loan", sc
                            )
                        )
                    }
                }
            }
            for (c in cheques) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(c.chequeNo, qLower, 110, 90, 72))
                sc = maxOf(sc, scoreFieldMatch(c.partyName, qLower, 82, 68, 50))
                sc = maxOf(sc, scoreFieldMatch(c.bankName, qLower, 70, 58, 42))
                sc = maxOf(sc, scoreFieldMatch(c.status, qLower, 60, 50, 38))
                if (numQuery.length >= 2) {
                    sc = maxOf(sc, matchesAmount(c.amount, numQuery).let { if (it > 0) it - 15 else 0 })
                }
                if (sc > 0) {
                    val sub = buildList {
                        if (c.chequeNo.isNotBlank()) add("Chq #${c.chequeNo}")
                        if (c.bankName.isNotBlank()) add(c.bankName)
                        if (c.date.isNotBlank()) add(c.date)
                    }.joinToString(" • ").ifBlank { "Cheque" }
                    results.add(GlobalSearchResult(GlobalEntityType.CHEQUE, c.id, c.partyName.ifBlank { "Cheque" }, sub, fmtCompactAmt(curSym, c.amount), c.status.ifBlank { "Cheque" }, sc))
                }
            }
            for (a in assets) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(a.name, qLower, 86, 70, 52))
                sc = maxOf(sc, scoreFieldMatch(a.category, qLower, 60, 50, 36))
                if (sc > 0) {
                    results.add(GlobalSearchResult(GlobalEntityType.ASSET, a.id, a.name, a.category.ifBlank { "Fixed Asset" }, fmtCompactAmt(curSym, a.value), "Asset", sc))
                }
            }
            for (g in godowns) {
                var sc = 0
                sc = maxOf(sc, scoreFieldMatch(g.name, qLower, 90, 74, 56))
                sc = maxOf(sc, scoreFieldMatch(g.location, qLower, 72, 60, 44))
                if (sc > 0) {
                    results.add(GlobalSearchResult(GlobalEntityType.GODOWN, g.id, g.name, g.location.ifBlank { "Godown / Store" }, "", "Godown", sc))
                }
            }
        }

        return results
            .sortedWith(compareByDescending<GlobalSearchResult> { it.score }.thenBy { it.title.lowercase(Locale.US) })
            .take(maxResults.coerceIn(10, 200))
    }
}
