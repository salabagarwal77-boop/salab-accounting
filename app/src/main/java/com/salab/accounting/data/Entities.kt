package com.salab.accounting.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "firms")
data class FirmEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val gstin: String = "",
    val state: String = "09-Uttar Pradesh",
    val addr: String = "",
    val bank: String = "",
    val ac: String = "",
    val ifsc: String = "",
    val upi: String = "",
    val invPrefix: String = "",
    val invStart: Int = 1,
    val isArchived: Boolean = false
)

@Entity(tableName = "parties")
data class PartyEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val phone: String = "",
    val gstin: String = "",
    val addr: String = "",
    val shipAddr: String = "",
    val state: String = "09-Uttar Pradesh",
    val groupName: String = "General",
    val bal: Double = 0.0,
    val creditLimit: Double = 0.0,
    val lastDate: String = ""
)

@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val type: String = "Goods",
    val code: String = "",
    val hsn: String = "",
    val gst: Double = 0.0,
    val unit: String = "Pcs",
    val secUnit: String = "",
    val conv: Double = 0.0,
    val saleRate: Double = 0.0,
    val wholeRate: Double = 0.0,
    val purchRate: Double = 0.0,
    val stock: Double = 0.0,
    val minStock: Double = 0.0,
    val variantsJson: String = "[]",
    val godownStocksJson: String = "{}"
)

@Entity(tableName = "transactions")
data class TxnEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val type: String,
    val no: String = "",
    val date: String = "",
    val partyId: Long = 0,
    val partyName: String = "",
    val total: Double = 0.0,
    val paidAmt: Double = 0.0,
    val balDue: Double = 0.0,
    val payMode: String = "Cash",
    val note: String = "",
    val itemsJson: String = "[]",
    val dueDate: String = "",
    val transport: String = "",
    val extraCharge: Double = 0.0,
    val roundOff: Double = 0.0,
    val isInterState: Boolean = false,
    val bankName: String = ""
)

@Entity(tableName = "boms")
data class BomEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val fgId: Long,
    val fgName: String,
    val variantName: String = "",
    val outQty: Double = 1.0,
    val materialsJson: String = "[]",
    val extraListJson: String = "[]"
)

@Entity(tableName = "banks")
data class BankEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val ac: String = "",
    val ifsc: String = "",
    val opening: Double = 0.0
)

@Entity(tableName = "productions")
data class ProductionEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val bomId: Long,
    val fgId: Long,
    val fgName: String,
    val qtyProduced: Double,
    val totalCost: Double,
    val unitCost: Double,
    val date: String,
    val note: String = ""
)

@Entity(tableName = "cheques")
data class ChequeEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val partyName: String,
    val bankName: String = "",
    val chequeNo: String = "",
    val amount: Double = 0.0,
    val date: String = "",
    val type: String = "Received",
    val status: String = "Pending"
)

@Entity(tableName = "loans")
data class LoanEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val title: String,
    val lender: String = "",
    val principal: Double = 0.0,
    val balance: Double = 0.0,
    val rate: Double = 0.0,
    val date: String = ""
)

@Entity(tableName = "assets")
data class AssetEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val category: String = "Equipment",
    val value: Double = 0.0,
    val date: String = ""
)

@Entity(tableName = "godowns")
data class GodownEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val location: String = ""
)

@Entity(tableName = "item_batches")
data class ItemBatchEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val itemId: Long,
    val itemName: String,
    val batchNo: String,
    val mfgDate: String = "",
    val expiryDate: String = "",
    val qty: Double = 0.0,
    val mrp: Double = 0.0,
    val purchRate: Double = 0.0,
    val supplierName: String = "",
    val notes: String = ""
)

@Entity(tableName = "item_serials")
data class ItemSerialEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val itemId: Long,
    val itemName: String,
    val serialNo: String,
    val imei2: String = "",
    val status: String = "In Stock",
    val warrantyMonths: Int = 0,
    val warrantyExpiry: String = "",
    val partyName: String = "",
    val billNo: String = "",
    val purchaseDate: String = "",
    val saleDate: String = "",
    val notes: String = ""
)

@Entity(tableName = "mfg_yield_logs")
data class MfgYieldLogEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val productionId: Long = 0L,
    val fgId: Long = 0L,
    val fgName: String,
    val batchDate: String = "",
    val expectedQty: Double = 0.0,
    val actualGoodQty: Double = 0.0,
    val wastageQty: Double = 0.0,
    val scrapQty: Double = 0.0,
    val scrapValue: Double = 0.0,
    val byProductName: String = "",
    val byProductQty: Double = 0.0,
    val byProductValue: Double = 0.0,
    val note: String = ""
)

@Entity(tableName = "job_work_challans")
data class JobWorkChallanEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val challanNo: String,
    val karigarId: Long = 0L,
    val karigarName: String,
    val karigarGstin: String = "",
    val direction: String = "Issue",
    val natureOfWork: String = "",
    val itemId: Long = 0L,
    val itemName: String,
    val hsn: String = "",
    val unit: String = "Pcs",
    val qty: Double = 0.0,
    val wastageQty: Double = 0.0,
    val itemValue: Double = 0.0,
    val pieceRate: Double = 0.0,
    val jobCharges: Double = 0.0,
    val challanDate: String = "",
    val dueDate: String = "",
    val assetType: String = "Inputs",
    val linkedIssueId: Long = 0L,
    val note: String = ""
)

@Entity(tableName = "route_assignments")
data class RouteAssignmentEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val partyId: Long,
    val partyName: String,
    val areaRoute: String = "",
    val salesmanName: String = "",
    val visitDay: String = "",
    val targetCollection: Double = 0.0,
    val visitSeq: Int = 0,
    val note: String = ""
)

@Entity(tableName = "beat_orders")
data class BeatOrderEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val orderNo: String,
    val orderDate: String = "",
    val salesmanName: String = "",
    val areaRoute: String = "",
    val partyId: Long = 0L,
    val partyName: String,
    val itemsSummary: String = "",
    val itemsJson: String = "[]",
    val totalAmount: Double = 0.0,
    val collectedAmt: Double = 0.0,
    val payMode: String = "Cash",
    val status: String = "Pending",
    val note: String = ""
)

@Entity(tableName = "project_sites")
data class ProjectSiteEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val name: String,
    val clientName: String = "",
    val location: String = "",
    val budget: Double = 0.0,
    val contractValue: Double = 0.0,
    val startDate: String = "",
    val endDate: String = "",
    val status: String = "Active",
    val note: String = ""
)

@Entity(tableName = "project_entries")
data class ProjectEntryEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val projectId: Long,
    val entryType: String = "Expense",
    val title: String,
    val partyName: String = "",
    val amount: Double = 0.0,
    val entryDate: String = "",
    val payMode: String = "Cash",
    val refNo: String = "",
    val note: String = ""
)

@Entity(tableName = "rental_ledgers")
data class RentalLedgerEntity(
    @PrimaryKey val id: Long,
    val firmId: Long,
    val challanNo: String,
    val partyId: Long = 0L,
    val partyName: String,
    val itemId: Long = 0L,
    val itemName: String,
    val unit: String = "Nos",
    val qty: Double = 0.0,
    val depositAmt: Double = 0.0,
    val rentRate: Double = 0.0,
    val rentPeriod: String = "Day",
    val issueDate: String = "",
    val dueReturnDate: String = "",
    val returnDate: String = "",
    val returnedQty: Double = 0.0,
    val damagedQty: Double = 0.0,
    val status: String = "Issued",
    val note: String = ""
)
