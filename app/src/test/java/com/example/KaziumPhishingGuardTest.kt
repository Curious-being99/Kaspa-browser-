package com.example.security

import com.example.model.KaspaTransactionItem
import org.junit.Assert.*
import org.junit.Test

class KaziumPhishingGuardTest {
    private val valid = "kaspa:" + "q".repeat(61)

    @Test fun invalidAddressIsBlocked() {
        val result = KaziumPhishingGuard.assess("bad", "kaspa", false, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.INVALID, result.level)
        assertTrue(result.blocksSend)
    }

    @Test fun reportedAddressIsBlocked() {
        val result = KaziumPhishingGuard.assess(valid, "kaspa", true, emptyList(), setOf(valid.uppercase()))
        assertEquals(RecipientRiskLevel.REPORTED, result.level)
        assertTrue(result.blocksSend)
    }

    @Test fun firstSeenAddressRequiresAcknowledgement() {
        val result = KaziumPhishingGuard.assess(valid, "kaspa", true, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.FIRST_SEEN, result.level)
        assertTrue(result.requiresAcknowledgement)
        assertFalse(result.blocksSend)
    }

    @Test fun priorHistoryIsShownWithoutClaimingSafety() {
        val tx = KaspaTransactionItem("tx1", 1234L, 2.0, "SENT", counterpartyAddress = valid)
        val result = KaziumPhishingGuard.assess(valid, "kaspa", true, listOf(tx), emptySet())
        assertEquals(RecipientRiskLevel.PREVIOUSLY_USED, result.level)
        assertEquals(1, result.sentCount)
        assertFalse(result.explanation.contains("safe.", ignoreCase = true))
    }

    @Test fun networkMismatchIsBlocked() {
        val result = KaziumPhishingGuard.assess(valid, "kaspatest", true, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.INVALID, result.level)
        assertTrue(result.blocksSend)
    }
}
