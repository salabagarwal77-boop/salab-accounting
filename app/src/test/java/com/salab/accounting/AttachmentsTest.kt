package com.salab.accounting

import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentsTest {

    @Test
    fun fileNameValidation_acceptsSafeImagesAndBlocksTraversal() {
        assertTrue(TxnAttachmentCodec.isValidAttachmentFileName("bilty_1735584000000_0.jpg"))
        assertTrue(TxnAttachmentCodec.isValidAttachmentFileName("bill-42.jpeg"))
        assertTrue(TxnAttachmentCodec.isValidAttachmentFileName("receipt.PNG"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName(""))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName("../secret.jpg"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName("folder/img.jpg"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName("folder\\img.jpg"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName(".hidden.jpg"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName("bad name.jpg"))
        assertFalse(TxnAttachmentCodec.isValidAttachmentFileName("payload.apk"))
    }

    @Test
    fun buildNewFileName_sanitizesPrefixAndUsesJpg() {
        val name = TxnAttachmentCodec.buildNewFileName("LR / Bill #1", 1735584000000L, 2)
        assertTrue(TxnAttachmentCodec.isValidAttachmentFileName(name))
        assertEquals("lr_bill_1_1735584000000_2.jpg", name)
    }

    @Test
    fun encodeParseStripRoundtrip_preservesUserNoteAndOtherTags() {
        val base = "Dispatch Agra [BNAME:Agra Depot] [PGSTIN:09ABCDE1234F1Z5]"
        val encoded = TxnAttachmentCodec.encodeAttachmentTag(
            base,
            listOf("bilty_1.jpg", "../evil.jpg", "bill_2.png", "bilty_1.jpg")
        )
        assertTrue(encoded.contains("[ATT:bilty_1.jpg,bill_2.png]"))
        assertFalse(encoded.contains("evil.jpg"))
        assertEquals(listOf("bilty_1.jpg", "bill_2.png"), TxnAttachmentCodec.parseAttachmentNames(encoded))
        assertEquals(base, TxnAttachmentCodec.stripAttachmentTag(encoded))
        assertEquals("Dispatch Agra", AccountingEngine.stripInternalTags(encoded))
    }

    @Test
    fun addAndRemoveAttachment_enforcesMaxFiveLimit() {
        var list = emptyList<String>()
        for (i in 0 until 7) {
            list = TxnAttachmentCodec.addAttachmentName(list, "p_$i.jpg")
        }
        assertEquals(TxnAttachmentCodec.MAX_ATTACHMENTS, list.size)
        assertEquals("p_0.jpg", list.first())
        assertEquals("p_4.jpg", list.last())

        val afterRemove = TxnAttachmentCodec.removeAttachmentName(list, "p_2.jpg")
        assertEquals(4, afterRemove.size)
        assertFalse(afterRemove.contains("p_2.jpg"))
    }

    @Test
    fun formatStorageSize_handlesBytesKbAndMb() {
        assertEquals("512 B", TxnAttachmentCodec.formatStorageSize(512L))
        assertEquals("142 KB", TxnAttachmentCodec.formatStorageSize(145_408L))
        assertEquals("1.5 MB", TxnAttachmentCodec.formatStorageSize((1.5 * 1024 * 1024).toLong()))
    }
}
