# Salab Accounting: GST & BOM — ProGuard / R8 Rules
# Target: AGP 8.5.2 (R8 full mode), Kotlin 1.9.24, Room 2.6.1 (KSP), Gson 2.11.0
# Note: Release minification (`isMinifyEnabled`) in app/build.gradle.kts stays false
#       until you opt in and verify a minified release APK on device.

# ---------- 1. Reflection, Generics & Stack Trace Attributes ----------
# Required for Gson TypeToken<List<...>>, Kotlin generics, and Room annotations.
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses
-keepattributes RuntimeVisibleAnnotations
-keepattributes RuntimeVisibleParameterAnnotations
-keepattributes AnnotationDefault
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------- 2. Room Database, DAO & Entities ----------
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Dao abstract class * { *; }
-keep class com.salab.accounting.data.AppDatabase { *; }
-keep class com.salab.accounting.data.AppDatabase_Impl { *; }
-keep class com.salab.accounting.data.AppDao { *; }
-keep class com.salab.accounting.data.AppDao_Impl { *; }
-dontwarn androidx.room.paging.**
-dontwarn androidx.sqlite.db.**

# ---------- 3. Gson 2.11.0 Core & TypeToken Rules (R8 Full Mode Safe) ----------
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keep class com.google.gson.stream.** { *; }
-keep class * implements com.google.gson.TypeAdapter { *; }
-keep class * implements com.google.gson.TypeAdapterFactory { *; }
-keep class * implements com.google.gson.JsonSerializer { *; }
-keep class * implements com.google.gson.JsonDeserializer { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep,allowobfuscation,allowshrinking class * {
    @com.google.gson.annotations.Expose <fields>;
}
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.JsonAdapter <fields>;
}
-dontwarn sun.misc.**
-dontwarn com.google.gson.internal.**
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# ---------- 4. App Gson-Serialized Models (Preserve Exact Field Names & Ctors) ----------
# Without @SerializedName, R8 field renaming would break Room JSON columns,
# SharedPreferences JSON blobs, and JSON backup import/export compatibility.

# Room Entities (also exported/imported directly inside JSON backups)
-keep class com.salab.accounting.data.FirmEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.PartyEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ItemEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.TxnEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.BomEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.BankEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ProductionEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ChequeEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.LoanEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.AssetEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.GodownEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ItemBatchEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ItemSerialEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.MfgYieldLogEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.JobWorkChallanEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.RouteAssignmentEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.BeatOrderEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ProjectSiteEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ProjectEntryEntity { <fields>; <init>(...); }
-keep class com.salab.accounting.data.RentalLedgerEntity { <fields>; <init>(...); }

# AccountingEngine & NativeExportUtils serialized nested/report DTOs
-keep class com.salab.accounting.data.AccountingEngine$ProdUsedItem { <fields>; <init>(...); }
-keep class com.salab.accounting.data.AccountingEngine$BillAllocation { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ReportKpi { <fields>; <init>(...); }
-keep class com.salab.accounting.data.ReportDataset { <fields>; <init>(...); }
-keep class com.salab.accounting.data.FyBackupResult { <fields>; <init>(...); }

# UI & AppPrefs JSON models (settings, metadata, trash, audit logs, vouchers, BOM)
-keep class com.salab.accounting.ui.TrashEntry { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.OpeningAuditEntry { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.PartyExtraMeta { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.PartySettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.ItemExtraMeta { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.TaxGstSettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.ItemSettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.GeneralSettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.TransactionSettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.InvoicePrintSettings { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.FirmPrefixes { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.AuditLogEntry { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.SizeVariant { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.BillLine { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.TransportDetails { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.TxnMeta { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.BomMaterial { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.BomExtraCost { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.ReportDef { <fields>; <init>(...); }
-keep class com.salab.accounting.ui.ReportFilterState { <fields>; <init>(...); }

# Feature-module Gson-serialized models (extra charges [CHGS], recurring templates, Job-Work [JW_LINES], Beat Order sync)
-keep class com.salab.accounting.features.billingpack.BillExtraCharge { <fields>; <init>(...); }
-keep class com.salab.accounting.features.billingpack.RecurringBillTemplate { <fields>; <init>(...); }
-keep class com.salab.accounting.features.fieldops.JobWorkLineItem { <fields>; <init>(...); }
-keep class com.salab.accounting.features.fieldops.BeatSyncEnvelope { <fields>; <init>(...); }
-keep class com.salab.accounting.features.fieldops.BeatOrderSyncItem { <fields>; <init>(...); }

# ---------- 5. Pure-JVM Kotlin Coroutines & Java Crypto / Zip Safety ----------
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.flow.**
