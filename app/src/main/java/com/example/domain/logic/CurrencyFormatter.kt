package com.example.domain.logic

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CurrencyFormatter {
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val brlFormatThreadLocal = object : ThreadLocal<NumberFormat>() {
        override fun initialValue(): NumberFormat = NumberFormat.getCurrencyInstance(ptBrLocale)
    }

    private val timestampFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM HH:mm", ptBrLocale)
    }

    fun formatBrl(value: Double): String {
        val formatter = brlFormatThreadLocal.get() ?: NumberFormat.getCurrencyInstance(ptBrLocale)
        return formatter.format(value)
    }

    /**
     * Parses Brazilian or standard decimal input such as "1.499,90", "1499,90", or "1499.90".
     */
    fun parseBrlInput(raw: String): Double? {
        val cleaned = raw.trim()
            .replace("R$", "")
            .replace(" ", "")
            .trim()
        if (cleaned.isEmpty()) return null
        val normalized = when {
            cleaned.contains(",") && cleaned.contains(".") -> {
                cleaned.replace(".", "").replace(",", ".")
            }
            cleaned.contains(",") -> {
                cleaned.replace(",", ".")
            }
            else -> cleaned
        }
        return normalized.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    fun formatTimestamp(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        val sdf = timestampFormatThreadLocal.get() ?: SimpleDateFormat("dd/MM HH:mm", ptBrLocale)
        return sdf.format(Date(epochMs))
    }
}
