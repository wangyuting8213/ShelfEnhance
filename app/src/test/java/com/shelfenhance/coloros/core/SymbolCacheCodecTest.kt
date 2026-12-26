package com.shelfenhance.coloros.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SymbolCacheCodecTest {

    @Test
    fun `buildApkFingerprint reacts to size timestamp and schema changes`() {
        val base = SymbolCacheCodec.buildApkFingerprint(12_345_678L, 1_700_000_000L, schemaVersion = 1)
        assertEquals("v1:12345678:1700000000", base)
        assertNotEquals(base, SymbolCacheCodec.buildApkFingerprint(12_345_679L, 1_700_000_000L, schemaVersion = 1))
        assertNotEquals(base, SymbolCacheCodec.buildApkFingerprint(12_345_678L, 1_700_000_001L, schemaVersion = 1))
        assertNotEquals(base, SymbolCacheCodec.buildApkFingerprint(12_345_678L, 1_700_000_000L, schemaVersion = 2))
    }

    @Test
    fun `encode and decode round-trips obfuscated and special characters`() {
        val fp = SymbolCacheCodec.buildApkFingerprint(5_000L, 99_999L)
        val input = linkedMapOf(
            "popup_menu_class" to "com.oplus.assistantscreen.cardcontainer.ui.extendEffects.c\$b",
            "card_param_method" to "getCardParamInfo\$card_container_impl_domesticRelease",
            "escaped_value" to "a=b\\c\nd"
        )
        val encoded = SymbolCacheCodec.encode(fp, input)
        val decoded = SymbolCacheCodec.decodeIfMatching(encoded, fp)
        assertEquals(input, decoded)
    }

    @Test
    fun `decodeIfMatching returns null on fingerprint mismatch`() {
        val fp1 = SymbolCacheCodec.buildApkFingerprint(100L, 200L)
        val fp2 = SymbolCacheCodec.buildApkFingerprint(100L, 201L)
        val encoded = SymbolCacheCodec.encode(fp1, mapOf("wrapper_class" to "a.b.i"))
        assertNull(SymbolCacheCodec.decodeIfMatching(encoded, fp2))
    }

    @Test
    fun `decodeIfMatching safely rejects blank and malformed payloads`() {
        val fp = SymbolCacheCodec.buildApkFingerprint(100L, 200L)
        assertNull(SymbolCacheCodec.decodeIfMatching("", fp))
        assertNull(SymbolCacheCodec.decodeIfMatching("   \n", fp))
        assertNull(SymbolCacheCodec.decodeIfMatching("wrapper_class=a.b.i\n", fp))
        assertNull(SymbolCacheCodec.decodeIfMatching("_fingerprint=$fp\nbroken_line_without_equals\n", fp))
        assertNull(SymbolCacheCodec.decodeIfMatching("_fingerprint=$fp\nkey=trailing_slash\\\n", fp))
        assertNull(SymbolCacheCodec.decodeIfMatching("_fingerprint=$fp\n", ""))
    }
}
