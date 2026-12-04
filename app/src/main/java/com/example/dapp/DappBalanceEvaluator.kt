package com.example.dapp

import com.example.network.kaspa.KaspaTransactionEngine
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

internal object DappBalanceEvaluator {

    data class ConnectBalanceState(
        val balanceDisplay: String,
        val insufficientFundsMessage: String? = null,
        val balanceUnavailable: Boolean = false
    )

    data class TxBalanceState(
        val walletBalanceDisplay: String,
        val insufficientFundsMessage: String? = null,
        val balanceUnavailable: Boolean = false
    )

    fun currencySymbolForNetwork(network: String): String = when {
        network.contains("Igra", ignoreCase = true) -> "iKAS"
        network.contains("Testnet", ignoreCase = true) &&
            !network.contains("Kasplex", ignoreCase = true) -> "tKAS"
        else -> "KAS"
    }

    fun parseSompiFromBalanceJson(json: JSONObject?): Long? {
        if (json == null || !json.has("balance") || json.isNull("balance")) return null
        val raw = json.opt("balance")
        val parsed = when (raw) {
            is Byte, is Short, is Int, is Long -> (raw as Number).toLong()
            is Number -> {
                val d = raw.toDouble()
                if (d.isFinite() && d >= 0.0 && d % 1.0 == 0.0) d.toLong() else null
            }
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        return parsed?.takeIf { it >= 0L }
    }

    fun formatSompi(sompi: Long, network: String): String {
        val safeSompi = sompi.coerceAtLeast(0L)
        val unit = currencySymbolForNetwork(network)
        val kas = KaspaTransactionEngine.sompiToKas(safeSompi)
        return "${KaspaTransactionEngine.formatKas(kas)} $unit"
    }

    fun evaluateConnectBalance(
        sompiResult: Result<Long>,
        network: String
    ): ConnectBalanceState {
        return sompiResult.fold(
            onSuccess = { sompi ->
                val display = formatSompi(sompi, network)
                val insufficientMsg = if (sompi <= 0L) {
                    "Insufficient funds on $network ($display available)."
                } else {
                    null
                }
                ConnectBalanceState(
                    balanceDisplay = display,
                    insufficientFundsMessage = insufficientMsg,
                    balanceUnavailable = false
                )
            },
            onFailure = {
                ConnectBalanceState(
                    balanceDisplay = "Unavailable ($network RPC error)",
                    insufficientFundsMessage = null,
                    balanceUnavailable = true
                )
            }
        )
    }

    fun formatWei(wei: BigInteger, currency: String): String {
        val safeWei = if (wei.signum() < 0) BigInteger.ZERO else wei
        if (safeWei == BigInteger.ZERO) return "0 $currency"
        val decimal = BigDecimal(safeWei).movePointLeft(18).stripTrailingZeros()
        val scaled = if (decimal.scale() > 8) decimal.setScale(8, java.math.RoundingMode.DOWN).stripTrailingZeros() else decimal
        return "${scaled.toPlainString()} $currency"
    }

    fun evaluateEvmConnectBalance(
        weiResult: Result<BigInteger>,
        chainName: String,
        currency: String
    ): ConnectBalanceState {
        return weiResult.fold(
            onSuccess = { wei ->
                val display = formatWei(wei, currency)
                val insufficientMsg = if (wei <= BigInteger.ZERO) {
                    "Insufficient funds on $chainName ($display available)."
                } else {
                    null
                }
                ConnectBalanceState(
                    balanceDisplay = display,
                    insufficientFundsMessage = insufficientMsg,
                    balanceUnavailable = false
                )
            },
            onFailure = {
                ConnectBalanceState(
                    balanceDisplay = "Unavailable ($chainName RPC error)",
                    insufficientFundsMessage = null,
                    balanceUnavailable = true
                )
            }
        )
    }

    fun evaluateTransactionBalance(
        sompiResult: Result<Long>,
        requiredSompi: Long,
        network: String
    ): TxBalanceState {
        return sompiResult.fold(
            onSuccess = { balSompi ->
                val balDisplay = formatSompi(balSompi, network)
                val insufficientMsg = when {
                    balSompi <= 0L -> if (requiredSompi > 0L) {
                        val reqDisplay = formatSompi(requiredSompi, network)
                        "Insufficient funds: Balance $balDisplay, required $reqDisplay."
                    } else {
                        "Insufficient funds on $network ($balDisplay available)."
                    }
                    requiredSompi > 0L && balSompi < requiredSompi -> {
                        val reqDisplay = formatSompi(requiredSompi, network)
                        "Insufficient funds: Balance $balDisplay, required $reqDisplay."
                    }
                    else -> null
                }
                TxBalanceState(
                    walletBalanceDisplay = balDisplay,
                    insufficientFundsMessage = insufficientMsg,
                    balanceUnavailable = false
                )
            },
            onFailure = {
                TxBalanceState(
                    walletBalanceDisplay = "Unavailable ($network RPC error)",
                    insufficientFundsMessage = null,
                    balanceUnavailable = true
                )
            }
        )
    }
}
