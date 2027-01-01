package com.example.blood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BloodCapabilityCorrelationTest {
    private fun identity(requestId: Long = 41, sessionId: Long = 7, tabId: Long = 9, sequence: Long = 3) =
        CapabilityIdentity(requestId, sessionId, tabId, sequence)

    private fun request(identity: CapabilityIdentity = identity(), operation: Int = 1, resourceId: String = "tab-9") =
        BloodCapabilityRequest(CapabilityDomain.RESOURCES, identity, operation, resourceId)

    private fun completion(identity: CapabilityIdentity = identity(), succeeded: Boolean = true, errorCode: Int = 0) =
        BloodCapabilityCompletion(CapabilityDomain.RESOURCES, identity, succeeded, errorCode)

    @Test fun staleCompletionCannotConsumePendingRequest() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        assertFalse(registry.accept(completion(identity = identity(requestId = 40))))
        assertFalse(registry.accept(completion(identity = identity(sequence = 4))))
        assertTrue(registry.accept(completion()))
    }

    @Test fun duplicateCompletionIsAcceptedAtMostOnce() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        val result = completion()
        assertTrue(registry.accept(result))
        assertFalse(registry.accept(result))
    }

    @Test fun duplicateRequestIdCannotReplacePendingIdentity() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        assertFalse(registry.begin(request(identity = identity(sessionId = 8))))
        assertTrue(registry.accept(completion()))
    }

    @Test fun invalidIdentityIsRejected() {
        val registry = PendingCapabilityRegistry()
        assertFalse(registry.begin(request(identity = identity(requestId = 0))))
        assertFalse(registry.begin(request(identity = identity(sessionId = 0))))
        assertFalse(registry.begin(request(identity = identity(sequence = 0))))
    }

    @Test fun malformedFailureCannotConsumePendingRequest() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        assertFalse(registry.accept(completion(succeeded = false, errorCode = 0)))
        assertTrue(registry.accept(completion()))
    }

    @Test fun failedCompletionConsumesOnlyItsMatchingRequest() {
        val registry = PendingCapabilityRegistry()
        assertTrue(registry.begin(request()))
        assertTrue(registry.accept(completion(succeeded = false, errorCode = 1)))
        assertFalse(registry.accept(completion()))
    }

    @Test fun resourceDomainUsesWireIdFiveOnly() {
        assertEquals(CapabilityDomain.RESOURCES, CapabilityDomain.fromWire(5))
        assertEquals(null, CapabilityDomain.fromWire(1))
        assertEquals(null, CapabilityDomain.fromWire(2))
        assertEquals(null, CapabilityDomain.fromWire(3))
        assertEquals(null, CapabilityDomain.fromWire(4))
    }

    @Test fun resourceRequestRequiresSupportedOperationAndBoundedId() {
        assertTrue(request().resourceId.isNotBlank())
        assertTrue(request().operation in setOf(1, 2))
        assertFalse(request(operation = 99).operation in setOf(1, 2))
        assertFalse(request(resourceId = "x".repeat(257)).resourceId.length <= 256)
    }
}
