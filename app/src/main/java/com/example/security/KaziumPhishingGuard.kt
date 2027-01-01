package com.example.security

import android.content.Context
import com.example.model.KaspaTransactionItem
import org.json.JSONArray

enum class RecipientRiskLevel { INVALID, REPORTED, FIRST_SEEN, PREVIOUSLY_USED }

data class RecipientRiskAssessment(
    val level: RecipientRiskLevel,
    val address: String,
    val sentCount: Int,
    val receivedCount: Int,
    val lastSeenAtMs: Long?,
    val explanation: String
) {
    val blocksSend: Boolean
        get() = level == RecipientRiskLevel.INVALID || level == RecipientRiskLevel.REPORTED

    val requiresAcknowledgement: Boolean
        get() = level == RecipientRiskLevel.FIRST_SEEN
}

/**
 * Local recipient safety checks. This is deliberately not represented as AML,
 * sanctions screening, or a global phishing verdict.
 */
object KaziumPhishingGuard {
    fun assess(
        address: String,
        expectedPrefix: String,
        isAddressValid: Boolean,
        history: List<KaspaTransactionItem>,
        reportedAddresses: Set<String>
    ): RecipientRiskAssessment {
        val clean = address.trim().lowercase()
        if (clean.isEmpty() || !isAddressValid || !clean.startsWith(expectedPrefix.lowercase() + ":")) {
            return RecipientRiskAssessment(
                RecipientRiskLevel.INVALID, clean, 0, 0, null,
                "Address format or selected-network check failed. Correct the recipient before sending."
            )
        }
        if (clean in reportedAddresses.map { it.trim().lowercase() }.toSet()) {
            return RecipientRiskAssessment(
                RecipientRiskLevel.REPORTED, clean, 0, 0, null,
                "This address is in your locally reported-risk list. Kazium blocks sending to locally reported addresses."
            )
        }

        val matches = history.filter { it.counterpartyAddress.trim().equals(clean, ignoreCase = true) }
        val sent = matches.count { it.type.equals("SENT", ignoreCase = true) }
        val received = matches.count { it.type.equals("RECEIVED", ignoreCase = true) }
        val lastSeen = matches.maxOfOrNull { it.blockTime }

        return if (matches.isEmpty()) {
            RecipientRiskAssessment(
                RecipientRiskLevel.FIRST_SEEN, clean, 0, 0, null,
                "This recipient does not appear in the wallet's available recent transaction history. A new address is not proof of fraud; verify it through a trusted channel."
            )
        } else {
            RecipientRiskAssessment(
                RecipientRiskLevel.PREVIOUSLY_USED, clean, sent, received, lastSeen,
                "This address appears in your available recent transaction history ($sent outgoing, $received incoming). Past interaction does not guarantee that the address is safe or belongs to the intended recipient."
            )
        }
    }
}

/** Device-local user reports; no addresses are uploaded to a third party. */
class KaziumReportedAddressStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kazium_phishing_guard_v1", Context.MODE_PRIVATE)

    fun getReportedAddresses(): Set<String> {
        val raw = prefs.getString("reported_addresses", "[]") ?: "[]"
        return runCatching {
            val json = JSONArray(raw)
            buildSet { for (i in 0 until json.length()) add(json.optString(i).trim().lowercase()) }
        }.getOrDefault(emptySet())
    }

    fun report(address: String): Boolean {
        val clean = address.trim().lowercase()
        if (clean.isBlank()) return false
        val updated = getReportedAddresses() + clean
        val json = JSONArray()
        updated.sorted().forEach(json::put)
        return prefs.edit().putString("reported_addresses", json.toString()).commit()
    }

    fun unreport(address: String): Boolean {
        val clean = address.trim().lowercase()
        val json = JSONArray()
        (getReportedAddresses() - clean).sorted().forEach(json::put)
        return prefs.edit().putString("reported_addresses", json.toString()).commit()
    }
}
