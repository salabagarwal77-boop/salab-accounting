package com.salab.accounting.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser

object JsonBackupImporter {
    data class ImportSummary(val firms: Int, val parties: Int, val items: Int, val txns: Int, val boms: Int, val firstFirmId: Long?)

    suspend fun importJson(jsonString: String, dao: AppDao): ImportSummary {
        val root = JsonParser.parseString(jsonString).asJsonObject
        val firmsArr = root.getAsJsonArray("firms") ?: return ImportSummary(0, 0, 0, 0, 0, null)

        val firms = mutableListOf<FirmEntity>()
        firmsArr.forEach { el ->
            val o = el.asJsonObject
            firms.add(
                FirmEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    name = o.optString("name", "My Firm"),
                    phone = o.optString("phone"),
                    email = o.optString("email"),
                    gstin = o.optString("gstin"),
                    state = o.optString("state", "09-Uttar Pradesh"),
                    addr = o.optString("addr"),
                    bank = o.optString("bank"),
                    ac = o.optString("ac"),
                    ifsc = o.optString("ifsc"),
                    upi = o.optString("upi"),
                    invPrefix = o.optString("invPrefix"),
                    invStart = o.optInt("invStart", 1)
                )
            )
        }
        dao.insertFirms(firms)

        val parties = mutableListOf<PartyEntity>()
        root.getAsJsonArray("parties")?.forEach { el ->
            val o = el.asJsonObject
            parties.add(
                PartyEntity(
                    id = o.optLong("id"),
                    firmId = o.optLong("firmId"),
                    name = o.optString("name"),
                    phone = o.optString("phone"),
                    gstin = o.optString("gstin"),
                    addr = o.optString("addr"),
                    shipAddr = o.optString("shipAddr"),
                    state = o.optString("state", "09-Uttar Pradesh"),
                    groupName = o.optString("group", "General"),
                    bal = o.optDouble("bal", 0.0),
                    creditLimit = o.optDouble("creditLimit", 0.0),
                    lastDate = o.optString("lastDate")
                )
            )
        }
        if (parties.isNotEmpty()) dao.insertParties(parties)

        val items = mutableListOf<ItemEntity>()
        root.getAsJsonArray("items")?.forEach { el ->
            val o = el.asJsonObject
            items.add(
                ItemEntity(
                    id = o.optLong("id"),
                    firmId = o.optLong("firmId"),
                    name = o.optString("name"),
                    type = o.optString("type", "Goods"),
                    code = o.optString("code"),
                    hsn = o.optString("hsn"),
                    gst = o.optDouble("gst", 0.0),
                    unit = o.optString("unit", "Pcs"),
                    secUnit = o.optString("secUnit"),
                    conv = o.optDouble("conv", 0.0),
                    saleRate = o.optDouble("saleRate", 0.0),
                    wholeRate = o.optDouble("wholeRate", 0.0),
                    purchRate = o.optDouble("purchRate", 0.0),
                    stock = o.optDouble("stock", 0.0),
                    minStock = o.optDouble("minStock", 0.0),
                    variantsJson = o.get("variants")?.toString() ?: o.optString("variantsJson", "[]"),
                    godownStocksJson = o.optString("godownStocksJson", "{}")
                )
            )
        }
        if (items.isNotEmpty()) dao.insertItems(items)

        val txns = mutableListOf<TxnEntity>()
        root.getAsJsonArray("txns")?.forEach { el ->
            val o = el.asJsonObject
            txns.add(
                TxnEntity(
                    id = o.optLong("id"),
                    firmId = o.optLong("firmId"),
                    type = o.optString("type"),
                    no = o.optString("no"),
                    date = o.optString("date"),
                    partyId = o.optLong("partyId"),
                    partyName = o.optString("partyName"),
                    total = o.optDouble("total", 0.0),
                    paidAmt = o.optDouble("paidAmt", 0.0),
                    balDue = o.optDouble("balDue", 0.0),
                    payMode = o.optString("payMode", "Cash"),
                    note = o.optString("note"),
                    itemsJson = o.get("items")?.toString() ?: o.optString("itemsJson", "[]"),
                    dueDate = o.optString("dueDate"),
                    transport = o.optString("transport"),
                    extraCharge = o.optDouble("extraCharge", 0.0),
                    roundOff = o.optDouble("roundOff", 0.0),
                    isInterState = if (o.has("isInterState") && !o.get("isInterState").isJsonNull) try { o.get("isInterState").asBoolean } catch (_: Exception) { false } else false,
                    bankName = o.optString("bankName")
                )
            )
        }
        if (txns.isNotEmpty()) dao.insertTxns(txns)

        val boms = mutableListOf<BomEntity>()
        root.getAsJsonArray("boms")?.forEach { el ->
            val o = el.asJsonObject
            boms.add(
                BomEntity(
                    id = o.optLong("id"),
                    firmId = o.optLong("firmId"),
                    fgId = o.optLong("fgId"),
                    fgName = o.optString("fgName"),
                    variantName = o.optString("variantName"),
                    outQty = o.optDouble("outQty", 1.0),
                    materialsJson = o.get("materials")?.toString() ?: "[]",
                    extraListJson = o.get("extraList")?.toString() ?: "[]"
                )
            )
        }
        if (boms.isNotEmpty()) dao.insertBoms(boms)

        val banks = mutableListOf<BankEntity>()
        root.getAsJsonArray("banks")?.forEach { el ->
            val o = el.asJsonObject
            banks.add(
                BankEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    firmId = o.optLong("firmId", firms.firstOrNull()?.id ?: 0L),
                    name = o.optString("name", "Bank"),
                    ac = o.optString("ac"),
                    ifsc = o.optString("ifsc"),
                    opening = o.optDouble("opening", 0.0)
                )
            )
        }
        if (banks.isNotEmpty()) dao.insertBanks(banks)

        val cheques = mutableListOf<ChequeEntity>()
        root.getAsJsonArray("cheques")?.forEach { el ->
            val o = el.asJsonObject
            cheques.add(
                ChequeEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    firmId = o.optLong("firmId", firms.firstOrNull()?.id ?: 0L),
                    partyName = o.optString("partyName"),
                    bankName = o.optString("bankName"),
                    chequeNo = o.optString("chequeNo"),
                    amount = o.optDouble("amount", 0.0),
                    date = o.optString("date"),
                    type = o.optString("type", "Received"),
                    status = o.optString("status", "Pending")
                )
            )
        }
        cheques.forEach { dao.insertCheque(it) }

        val loans = mutableListOf<LoanEntity>()
        root.getAsJsonArray("loans")?.forEach { el ->
            val o = el.asJsonObject
            loans.add(
                LoanEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    firmId = o.optLong("firmId", firms.firstOrNull()?.id ?: 0L),
                    title = o.optString("title"),
                    lender = o.optString("lender"),
                    principal = o.optDouble("principal", 0.0),
                    balance = o.optDouble("balance", 0.0),
                    rate = o.optDouble("rate", 0.0),
                    date = o.optString("date")
                )
            )
        }
        loans.forEach { dao.insertLoan(it) }

        val assets = mutableListOf<AssetEntity>()
        root.getAsJsonArray("assets")?.forEach { el ->
            val o = el.asJsonObject
            assets.add(
                AssetEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    firmId = o.optLong("firmId", firms.firstOrNull()?.id ?: 0L),
                    name = o.optString("name"),
                    category = o.optString("category", "Equipment"),
                    value = o.optDouble("value", 0.0),
                    date = o.optString("date")
                )
            )
        }
        assets.forEach { dao.insertAsset(it) }

        val godowns = mutableListOf<GodownEntity>()
        root.getAsJsonArray("godowns")?.forEach { el ->
            val o = el.asJsonObject
            godowns.add(
                GodownEntity(
                    id = o.optLong("id", System.currentTimeMillis()),
                    firmId = o.optLong("firmId", firms.firstOrNull()?.id ?: 0L),
                    name = o.optString("name"),
                    location = o.optString("location")
                )
            )
        }
        godowns.forEach { dao.insertGodown(it) }

        return ImportSummary(firms.size, parties.size, items.size, txns.size, boms.size, firms.firstOrNull()?.id)
    }

    private fun JsonObject.optString(key: String, default: String = ""): String =
        if (has(key) && !get(key).isJsonNull) get(key).asString else default

    private fun JsonObject.optLong(key: String, default: Long = 0L): Long =
        if (has(key) && !get(key).isJsonNull) try { get(key).asLong } catch (_: Exception) { default } else default

    private fun JsonObject.optInt(key: String, default: Int = 0): Int =
        if (has(key) && !get(key).isJsonNull) try { get(key).asInt } catch (_: Exception) { default } else default

    private fun JsonObject.optDouble(key: String, default: Double = 0.0): Double =
        if (has(key) && !get(key).isJsonNull) try { get(key).asDouble } catch (_: Exception) { default } else default
}
