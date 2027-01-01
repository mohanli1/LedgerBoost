package com.mohanli1.ledgerboost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val apkHash = "a".repeat(64)
    private val certHash = "b".repeat(64)

    @Test
    fun parseSha256_readsWholeLineDeclaration() {
        val body = "更新说明\n\nSHA-256: $apkHash\n"
        assertEquals(apkHash, UpdateChecker.parseSha256(body))
    }

    @Test
    fun parseSha256_ignoresCertificateHashAndInlineHash() {
        // 证书指纹常以其他格式出现，不能被误取为安装包哈希
        val body = "签名证书 SHA-256 指纹：$certHash\n校验值 $certHash 见附件\n"
        assertNull(UpdateChecker.parseSha256(body))
    }

    @Test
    fun parseSha256_picksApkHashWhenCertHashAlsoPresent() {
        val body = "证书 SHA-256: $certHash（签名）\nSHA-256: $apkHash\n"
        assertEquals(apkHash, UpdateChecker.parseSha256(body))
    }

    @Test
    fun parseSha256_missingReturnsNull() {
        assertNull(UpdateChecker.parseSha256("只有更新说明，没有校验值"))
        assertNull(UpdateChecker.parseSha256(""))
    }

    @Test
    fun parseSha256_uppercaseHashNormalizedToLowercase() {
        val upper = "ABCDEF0123456789".repeat(4)
        assertEquals(upper.lowercase(), UpdateChecker.parseSha256("SHA-256: $upper"))
    }

    @Test
    fun parseSha256_rejectsWrongLength() {
        assertNull(UpdateChecker.parseSha256("SHA-256: ${"a".repeat(63)}"))
        assertNull(UpdateChecker.parseSha256("SHA-256: ${"a".repeat(65)}"))
    }

    @Test
    fun isNewer_comparesVersions() {
        assertTrue(UpdateChecker.isNewer("1.2.11", "1.2.10"))
        assertTrue(UpdateChecker.isNewer("1.3.0", "1.2.10"))
        assertTrue(UpdateChecker.isNewer("v2.0.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("1.2.10", "1.2.10"))
        assertFalse(UpdateChecker.isNewer("1.2.9", "1.2.10"))
        assertFalse(UpdateChecker.isNewer("1.2", "1.2.0"))
    }
}
