package com.example.util

import java.util.Currency
import java.util.Locale

fun deviceCurrencySymbol(locale: Locale = Locale.getDefault()): String {
    return try {
        val symbol = Currency.getInstance(locale).getSymbol(locale)
        symbol.takeIf { it.isNotBlank() } ?: "$"
    } catch (_: Exception) {
        "$"
    }
}

fun formatCurrency(amount: Double, locale: Locale = Locale.getDefault()): String {
    val symbol = deviceCurrencySymbol(locale)
    val safeAmount = if (amount.isFinite()) amount else 0.0
    return "$symbol${String.format(locale, "%.2f", safeAmount)}"
}
