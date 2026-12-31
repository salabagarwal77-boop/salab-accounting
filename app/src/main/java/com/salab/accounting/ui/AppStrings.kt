package com.salab.accounting.ui

import androidx.compose.runtime.mutableStateOf

/**
 * Lightweight, zero-overhead multi-language string switcher supporting
 * English, Hinglish, Hindi (हिन्दी), Gujarati (ગુજરાતી), and Marathi (मराठी).
 * Updates live via Compose Snapshot state when changed in Settings -> General -> App Language.
 */
object AppStrings {
    val SUPPORTED_LANGUAGES = listOf("English", "Hinglish", "Hindi", "Gujarati", "Marathi")

    private val activeLang = mutableStateOf("English")

    val currentLanguage: String get() = activeLang.value

    fun setLanguage(lang: String) {
        activeLang.value = when {
            lang.equals("Hinglish", ignoreCase = true) -> "Hinglish"
            lang.equals("Hindi", ignoreCase = true) || lang.contains("हिन्दी") -> "Hindi"
            lang.equals("Gujarati", ignoreCase = true) || lang.contains("ગુજરાતી") -> "Gujarati"
            lang.equals("Marathi", ignoreCase = true) || lang.contains("मराठी") -> "Marathi"
            else -> "English"
        }
    }

    fun languageDisplayLabel(lang: String): String = when (lang) {
        "Hindi" -> "Hindi (हिन्दी)"
        "Gujarati" -> "Gujarati (ગુજરાતી)"
        "Marathi" -> "Marathi (मराठी)"
        else -> lang
    }

    val isHinglish: Boolean get() = activeLang.value == "Hinglish"

    /** Inline bilingual picker (legacy 2-arg call sites stay 100% compatible). */
    fun tr(en: String, hi: String): String = if (activeLang.value == "English") en else hi

    /** 5-language picker with safe English/Hinglish fallback. */
    fun pick(en: String, hinglish: String, hi: String, gu: String, mr: String): String = when (activeLang.value) {
        "Hinglish" -> hinglish
        "Hindi" -> hi
        "Gujarati" -> gu
        "Marathi" -> mr
        else -> en
    }

    // Common Actions
    val save: String get() = pick("Save", "Save karein", "सेव करें", "સેવ કરો", "सेव्ह करा")
    val cancel: String get() = pick("Cancel", "Radd karein", "रद्द करें", "રદ કરો", "रद्द करा")
    val delete: String get() = pick("Delete", "Delete karein", "हटाएँ", "કાઢી નાખો", "हटवा")
    val close: String get() = pick("Close", "Band karein", "बंद करें", "બંધ કરો", "बंद करा")
    val edit: String get() = pick("Edit", "Badlein", "बदलें", "બદલો", "बदला")
    val back: String get() = pick("Back", "Peeche", "पीछे", "પાછળ", "मागे")
    val search: String get() = pick("Search", "Khojein", "खोजें", "શોધો", "शोधा")
    val done: String get() = pick("Done", "Ho gaya", "हो गया", "થઈ ગયું", "झाले")

    // Main Tabs & Header
    val tabParties: String get() = pick("Parties", "Parties", "पार्टियां", "પાર્ટીઓ", "पार्टी")
    val tabTransactions: String get() = pick("Transactions", "Len-Den", "लेन-देन", "લેવડ-દેવડ", "व्यवहार")
    val tabItems: String get() = pick("Items", "Items", "आइटम", "આઇટમ", "आयटम")
    val searchPartyHint: String get() = pick(
        "Search party, phone, group...",
        "Party, phone, group khojein...",
        "पार्टी, फोन, ग्रुप खोजें...",
        "પાર્ટી, ફોન, ગ્રુપ શોધો...",
        "पार्टी, फोन, ग्रुप शोधा..."
    )
    val searchItemHint: String get() = pick(
        "Search item, HSN, code...",
        "Item, HSN, code khojein...",
        "आइटम, HSN, कोड खोजें...",
        "આઇટમ, HSN, કોડ શોધો...",
        "आयटम, HSN, कोड शोधा..."
    )
    val searchTxnHint: String get() = pick(
        "Search party, bill no...",
        "Party, bill no khojein...",
        "पार्टी, बिल नं. खोजें...",
        "પાર્ટી, બિલ નં. શોધો...",
        "पार्टी, बिल क्र. शोधा..."
    )
    val globalSearchHint: String get() = pick(
        "Bill no, amount, GSTIN, phone, vehicle...",
        "Bill no, amount, GSTIN, phone, gadi...",
        "बिल नं., राशि, GSTIN, फोन, गाड़ी...",
        "બિલ નં., રકમ, GSTIN, ફોન, વાહન...",
        "बिल क्र., रक्कम, GSTIN, फोन, गाडी..."
    )
    val youllGet: String get() = pick("You'll Get", "Aapko Milenge", "आपको मिलेंगे", "તમને મળશે", "तुम्हाला मिळतील")
    val youllGive: String get() = pick("You'll Give", "Aapko Dene Hain", "आपको देने हैं", "તમારે આપવાના", "तुम्हाला द्यायचे")
    val saleThisMonth: String get() = pick("Sale (This Month)", "Bikri (Is Mahine)", "बिक्री (इस माह)", "વેચાણ (આ મહિને)", "विक्री (या महिन्यात)")
    val todaysSale: String get() = pick("Today's Sale", "Aaj ki Bikri", "आज की बिक्री", "આજનું વેચાણ", "आजची विक्री")
    val pendingParties: String get() = pick("Pending Parties", "Baaki Parties", "बाकी पार्टियां", "બાકી પાર્ટીઓ", "थकीत पार्टी")
    val topItem: String get() = pick("Top Item", "Sabse Zyada Bika", "सबसे ज़्यादा बिका", "ટોપ આઇટમ", "टॉप आयटम")
    val takePayment: String get() = pick("Take Payment", "Payment Lein", "पेमेंट लें", "પેમેન્ટ લો", "पेमेंट घ्या")
    val addSale: String get() = pick("Add Sale", "Sale Banayein", "सेल बनाएँ", "બિલ બનાવો", "विक्री बिल")

    // Drawer Labels
    val drawerParties: String get() = pick("Parties", "Parties", "पार्टियां", "પાર્ટીઓ", "पार्टी")
    val drawerItems: String get() = pick("Items", "Items", "आइटम", "આઇટમ", "आयटम")
    val drawerGlobalSearch: String get() = pick("Global Search", "Sab Khojein", "ग्लोबल खोज", "ગ્લોબલ શોધ", "ग्लोबल शोध")
    val drawerBulkImport: String get() = pick("Bulk Import CSV / Excel", "Bulk Import CSV / Excel", "CSV / Excel इम्पोर्ट", "CSV / Excel ઇમ્પોર્ટ", "CSV / Excel इम्पोर्ट")
    val drawerDashboard: String get() = pick("Business Dashboard", "Business Dashboard", "बिज़नेस डैशबोर्ड", "બિઝનેસ ડેશબોર્ડ", "बिझनेस डॅशबोर्ड")
    val drawerPartyPerf: String get() = pick("Party Performance", "Party Performance", "पार्टी परफ़ॉर्मेंस", "પાર્ટી પરફોર્મન્સ", "पार्टी कामगिरी")
    val drawerPartyPerfSub: String get() = pick("Best buyers, profit & score", "Best grahak, munafa aur score", "बेस्ट ग्राहक, मुनाफा व स्कोर", "શ્રેષ્ઠ ગ્રાહક, નફો અને સ્કોર", "सर्वोत्तम ग्राहक, नफा व स्कोर")
    val drawerItemPerf: String get() = pick("Item Performance", "Item Performance", "आइटम परफ़ॉर्मेंस", "આઇટમ પરફોર્મન્સ", "आयटम कामगिरी")
    val drawerItemPerfSub: String get() = pick("Best sellers, margin & dead stock", "Best items, margin aur dead stock", "बेस्ट आइटम, मार्जिन व डेड स्टॉक", "શ્રેષ્ઠ આઇટમ, માર્જિન અને ડેડ સ્ટોક", "सर्वोत्तम आयटम, मार्जिन व डेड स्टॉक")
    val drawerReports: String get() = pick("Reports", "Reports", "रिपोर्ट्स", "રિપોર્ટ્સ", "अहवाल")
    val drawerSale: String get() = pick("Sale", "Bikri (Sale)", "बिक्री (Sale)", "વેચાણ (Sale)", "विक्री (Sale)")
    val drawerPurchase: String get() = pick("Purchase", "Kharid (Purchase)", "खरीद (Purchase)", "ખરીદી (Purchase)", "खरेदी (Purchase)")
    val drawerExpense: String get() = pick("Expense", "Kharch (Expense)", "खर्च (Expense)", "ખર્ચ (Expense)", "खर्च (Expense)")
    val drawerOtherIncome: String get() = pick("Other Income", "Anya Aamdani", "अन्य आय", "અન્ય આવક", "इतर उत्पन्न")
    val drawerMfgBom: String get() = pick("Manufacturing & BOM", "Manufacturing & BOM", "मैन्युफैक्चरिंग व BOM", "મેન્યુફેક્ચરિંગ અને BOM", "मॅन्युफॅक्चरिंग व BOM")
    val drawerCashBank: String get() = pick("Cash, Bank & Assets", "Cash, Bank & Assets", "कैश, बैंक व एसेट्स", "રોકડ, બેંક અને એસેટ્સ", "रोख, बँक व मालमत्ता")
    val drawerCatalog: String get() = pick("Rate Card & Catalog", "Rate Card & Catalog", "रेट कार्ड व कैटलॉग", "રેટ કાર્ડ અને કેટલોગ", "रेट कार्ड व कॅटलॉग")
    val drawerSettings: String get() = pick("Settings", "Settings", "सेटिंग्स", "સેટિંગ્સ", "सेटिंग्ज")
    val drawerBackup: String get() = pick("Backup/Restore", "Backup/Restore", "बैकअप/रिस्टोर", "બેકઅપ/રિસ્ટોર", "बॅकअप/रिस्टोअर")
    val drawerUtilities: String get() = pick("Utilities", "Utilities", "यूटिलिटीज़", "યુટિલિટીઝ", "युटिलिटीज")
    val pinLockSub: String get() = pick(
        "Firm logo, signature & App Lock",
        "Firm logo, signature aur App Lock",
        "फर्म लोगो, साइन व ऐप लॉक",
        "ફર્મ લોગો, સાઈન અને એપ લોક",
        "फर्म लोगो, सही व अ‍ॅप लॉक"
    )
}
