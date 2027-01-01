package com.example.security

import com.example.model.KaspaTransactionItem
import org.junit.Assert.*
import org.junit.Test

class KaziumPhishingGuardTest {
    private val address = "kaspa:" + "q".repeat(61)

    @Test fun invalidAddressIsBlocked() {
        val result = KaziumPhishingGuard.assess("not-an-address", "kaspa", false, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.INVALID, result.level)
        assertTrue(result.blocksSend)
    }

    @Test fun wrongNetworkIsBlocked() {
        val result = KaziumPhishingGuard.assess(address, "kaspatest", true, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.INVALID, result.level)
        assertTrue(result.blocksSend)
    }

    @Test fun locallyReportedAddressIsBlocked() {
        val result = KaziumPhishingGuard.assess(address, "kaspa", true, emptyList(), setOf(address.uppercase()))
        assertEquals(RecipientRiskLevel.REPORTED, result.level)
        assertTrue(result.blocksSend)
    }

    @Test fun firstSeenAddressRequiresAcknowledgement() {
        val result = KaziumPhishingGuard.assess(address, "kaspa", true, emptyList(), emptySet())
        assertEquals(RecipientRiskLevel.FIRST_SEEN, result.level)
        assertTrue(result.requiresAcknowledgement)
        assertFalse(result.blocksSend)
    }

    @Test fun historyMatchIsReportedAsPreviouslyUsedNotAsSafe() {
        val tx = KaspaTransactionItem(
            txId = "ab".repeat(32),
            blockTime = 1_700_000_000_000L,
            amountKas = 2.0,
            type = "SENT",
            counterpartyAddress = address
        )
        val result = KaziumPhishingGuard.assess(address, "kaspa", true, listOf(tx), emptySet())
        assertEquals(RecipientRiskLevel.PREVIOUSLY_USED, result.level)
        assertFalse(result.blocksSend)
        assertTrue(result.explanation.contains("does not guarantee"))
    }

    @Test fun reportStorePersistsAndRemovesAddress() {
        val context = org.robolectric.RuntimeEnvironment.getApplication<android.app.Application>()
        val store = KaziumReportedAddressStore(context)
        store.unreport(address)
        assertTrue(store.report(address))
        assertTrue(store.getReportedAddresses().contains(address))
        assertTrue(store.unreport(address))
        assertFalse(store.getReportedAddresses().contains(address))
    }
}
