package com.vk.interiornotes.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** Money received from the client against a project. */
@Serializable
data class Payment(
    val id: String = UUID.randomUUID().toString(),
    val amount: Double,
    val date: Long = System.currentTimeMillis(),
    /** Cash, UPI, Bank transfer, Cheque... */
    val mode: String = "",
    /** Which milestone this pays for, or any note. */
    val note: String = "",
)

/** One generated quotation PDF, kept so earlier versions can be reopened and compared. */
@Serializable
data class QuoteVersion(
    val number: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val subtotal: Double,
    val discountPct: Double,
    val gstPct: Double,
    val total: Double,
    /** File name inside the app's quotes folder for this project. */
    val fileName: String,
)

object ProjectMoney {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun payments(raw: String): List<Payment> =
        if (raw.isBlank()) emptyList() else runCatching { json.decodeFromString(ListSerializer(Payment.serializer()), raw) }.getOrDefault(emptyList())

    fun encodePayments(list: List<Payment>): String = json.encodeToString(ListSerializer(Payment.serializer()), list)

    fun quotes(raw: String): List<QuoteVersion> =
        if (raw.isBlank()) emptyList() else runCatching { json.decodeFromString(ListSerializer(QuoteVersion.serializer()), raw) }.getOrDefault(emptyList())

    fun encodeQuotes(list: List<QuoteVersion>): String = json.encodeToString(ListSerializer(QuoteVersion.serializer()), list)

    /**
     * Milestones from terms like "10% Booking • 40% Production • 40% Delivery • 10% Handover" as (label, percent).
     * Anything without a percentage is ignored.
     */
    fun milestones(terms: String): List<Pair<String, Double>> =
        terms.split('•', '\n', ';', ',').mapNotNull { part ->
            val m = Regex("""(\d+(?:\.\d+)?)\s*%\s*(.*)""").find(part.trim()) ?: return@mapNotNull null
            val pct = m.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            m.groupValues[2].trim().ifBlank { "Milestone" } to pct
        }

    /** How much of each milestone is covered by [received], in order: (label, due amount, covered amount). */
    fun milestoneStatus(terms: String, total: Double, received: Double): List<Triple<String, Double, Double>> {
        var left = received
        return milestones(terms).map { (label, pct) ->
            val due = total * pct / 100.0
            val covered = left.coerceIn(0.0, due)
            left -= covered
            Triple(label, due, covered)
        }
    }
}
