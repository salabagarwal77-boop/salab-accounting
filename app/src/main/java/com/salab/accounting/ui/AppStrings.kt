package com.salab.accounting.ui

import androidx.compose.runtime.mutableStateOf

/**
 * Lightweight, zero-overhead English / Hinglish string switcher.
 * Updates live via Compose Snapshot state when the user changes
 * Settings -> General -> App Language.
 */
object AppStrings {
    private val activeLang = mutableStateOf("English")

    val currentLanguage: String get() = activeLang.value

    fun setLanguage(lang: String) {
        activeLang.value = if (lang.equals("Hinglish", ignoreCase = true)) "Hinglish" else "English"
    }

    val isHinglish: Boolean get() = activeLang.value == "Hinglish"

    /** Inline bilingual picker: returns Hinglish or English based on the active App Language. */
    fun tr(en: String, hi: String): String = if (isHinglish) hi else en

    // Common Actions
    val save: String get() = tr("Save", "Save karein")
    val cancel: String get() = tr("Cancel", "Radd karein")
    val delete: String get() = tr("Delete", "Delete karein")
    val close: String get() = tr("Close", "Band karein")
    val edit: String get() = tr("Edit", "Badlein")
    val back: String get() = tr("Back", "Peeche")
    val search: String get() = tr("Search", "Khojein")
    val done: String get() = tr("Done", "Ho gaya")

    // Main Tabs & Header
    val tabParties: String get() = tr("Parties", "Parties")
    val tabTransactions: String get() = tr("Transactions", "Len-Den")
    val tabItems: String get() = tr("Items", "Items")
    val searchPartyHint: String get() = tr("Search party, phone, group...", "Party, phone, group khojein...")
    val searchItemHint: String get() = tr("Search item, HSN, code...", "Item, HSN, code khojein...")
    val searchTxnHint: String get() = tr("Search party, bill no...", "Party, bill no khojein...")
    val youllGet: String get() = tr("You'll Get", "Aapko Milenge")
    val youllGive: String get() = tr("You'll Give", "Aapko Dene Hain")
    val saleThisMonth: String get() = tr("Sale (This Month)", "Bikri (Is Mahine)")
    val todaysSale: String get() = tr("Today's Sale", "Aaj ki Bikri")
    val pendingParties: String get() = tr("Pending Parties", "Baaki Parties")
    val topItem: String get() = tr("Top Item", "Sabse Zyada Bika")
    val takePayment: String get() = tr("Take Payment", "Payment Lein")
    val addSale: String get() = tr("Add Sale", "Sale Banayein")

    // Drawer Labels
    val drawerParties: String get() = tr("Parties", "Parties")
    val drawerItems: String get() = tr("Items", "Items")
    val drawerDashboard: String get() = tr("Business Dashboard", "Business Dashboard")
    val drawerPartyPerf: String get() = tr("Party Performance", "Party Performance")
    val drawerPartyPerfSub: String get() = tr("Best buyers, profit & score", "Best grahak, munafa aur score")
    val drawerItemPerf: String get() = tr("Item Performance", "Item Performance")
    val drawerItemPerfSub: String get() = tr("Best sellers, margin & dead stock", "Best items, margin aur dead stock")
    val drawerReports: String get() = tr("Reports", "Reports")
    val drawerSale: String get() = tr("Sale", "Bikri (Sale)")
    val drawerPurchase: String get() = tr("Purchase", "Kharid (Purchase)")
    val drawerExpense: String get() = tr("Expense", "Kharch (Expense)")
    val drawerOtherIncome: String get() = tr("Other Income", "Anya Aamdani")
    val drawerMfgBom: String get() = tr("Manufacturing & BOM", "Manufacturing & BOM")
    val drawerCashBank: String get() = tr("Cash, Bank & Assets", "Cash, Bank & Assets")
    val drawerCatalog: String get() = tr("Rate Card & Catalog", "Rate Card & Catalog")
    val drawerSettings: String get() = tr("Settings", "Settings")
    val drawerBackup: String get() = tr("Backup/Restore", "Backup/Restore")
    val drawerUtilities: String get() = tr("Utilities", "Utilities")
    val pinLockSub: String get() = tr("Firm logo, signature & App Lock", "Firm logo, signature aur App Lock")
}
