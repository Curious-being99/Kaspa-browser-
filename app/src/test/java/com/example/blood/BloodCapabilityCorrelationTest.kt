package com.example.blood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodCapabilityCorrelationTest {
    private fun identity(
        requestId: Long = 41,
        sessionId: Long = 7,
        tabId: Long = 9,
        sequence: Long = 3
    ) = CapabilityIdentity(requestId, sessionId, tabId, sequence)

    private fun request(
        domain: CapabilityDomain = CapabilityDomain.STORAGE,
        identity: CapabilityIdentity = identity()
    ) = BloodCapabilityRequest(domain, identity, operation = 1, origin = "https://kaspa.org")

    private fun completion(
        domain: CapabilityDomain = CapabilityDomain.STORAGE,
        identity: CapabilityIdentity = identity(),
        succeeded: Boolean = true,
        errorCode: Int = 0
    ) = BloodCapabilityCompletion(domain, identity, succeeded, errorCode)

    @Test fun staleCompletionCannotConsumePendingRequestOrAdvanceRevision() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        assertFalse(registry.accept(completion(identity = identity(requestId = 40))))
        assertEquals(1, registry.pendingCount(CapabilityDomain.STORAGE))
        assertEquals(0L, registry.successfulRevision)
    }

    @Test fun duplicateCompletionIsAcceptedAtMostOnce() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request(domain = CapabilityDomain.HISTORY)))
        val result = completion(domain = CapabilityDomain.HISTORY)
        assertTrue(registry.accept(result))
        assertFalse(registry.accept(result))
        assertEquals(0, registry.pendingCount(CapabilityDomain.HISTORY))
        assertEquals(1L, registry.successfulRevision)
    }

    @Test fun mismatchedDomainCannotCompleteAnotherServiceRequest() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request(domain = CapabilityDomain.COOKIES)))
        assertFalse(registry.accept(completion(domain = CapabilityDomain.NETWORK)))
        assertEquals(1, registry.pendingCount(CapabilityDomain.COOKIES))
        assertEquals(0, registry.pendingCount(CapabilityDomain.NETWORK))
        assertEquals(0L, registry.successfulRevision)
    }

    @Test fun mismatchedSessionTabOrSequenceCannotMutateState() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        val mismatches = listOf(
            identity(sessionId = 8),
            identity(tabId = 10),
            identity(sequence = 4)
        )
        mismatches.forEach { wrong ->
            assertFalse(registry.accept(completion(identity = wrong)))
        }
        assertEquals(1, registry.pendingCount(CapabilityDomain.STORAGE))
        assertEquals(0L, registry.successfulRevision)
    }

    @Test fun failedCompletionReleasesOnlyItsRequestAndDoesNotAdvanceRevision() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request(domain = CapabilityDomain.RESOURCES)))
        assertTrue(registry.accept(completion(
            domain = CapabilityDomain.RESOURCES,
            succeeded = false,
            errorCode = 9001
        )))
        assertEquals(0, registry.pendingCount(CapabilityDomain.RESOURCES))
        assertEquals(0L, registry.successfulRevision)
    }

    @Test fun malformedFailureCannotConsumePendingRequest() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request(domain = CapabilityDomain.NETWORK)))
        assertFalse(registry.accept(completion(
            domain = CapabilityDomain.NETWORK,
            succeeded = false,
            errorCode = 0
        )))
        assertEquals(1, registry.pendingCount(CapabilityDomain.NETWORK))
        assertEquals(0L, registry.successfulRevision)
    }

    @Test fun allFiveServiceDomainsKeepIndependentPendingIdentities() {
        val registry = PendingCapabilityRegistry()
        CapabilityDomain.entries.forEachIndexed { index, domain ->
            assertTrue(registry.begin(request(domain, identity(requestId = index + 1L))))
        }
        CapabilityDomain.entries.forEach { domain ->
            assertEquals(1, registry.pendingCount(domain))
        }
    }
}
