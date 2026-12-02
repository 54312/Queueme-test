package com.example.util

import android.content.Context
import android.content.Intent
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.QueueTicketEntity
import com.example.data.model.TicketHistoryEntity
import com.example.data.model.TicketStatus
import com.example.data.model.formatQuantityNumber
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun formatTicketReceipt(
    shopName: String,
    formattedToken: String,
    customerName: String,
    serviceSummary: String,
    totalQuantity: Double,
    totalPrice: Double,
    paymentStatus: PaymentStatus,
    paymentMethod: PaymentMethod,
    ticketStatus: TicketStatus,
    customerNote: String = "",
    timestampMillis: Long? = null,
    locale: Locale = Locale.getDefault(),
    originalPrice: Double = 0.0,
    discountAmount: Double = 0.0,
    coinsRedeemed: Long = 0L
): String {
    val cleanShop = shopName.trim().ifBlank { "QueueMe Shop" }
    val cleanCustomer = customerName.trim().ifBlank { "Customer" }
    val cleanService = serviceSummary.trim().ifBlank { "General Walk-in" }
    val safeQty = totalQuantity.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val formattedQty = formatQuantityNumber(safeQty)
    val paymentLabel = if (paymentStatus == PaymentStatus.PAID) {
        "Paid (${paymentMethod.displayLabel()})"
    } else {
        "Pay at Counter (Unpaid)"
    }
    val statusLabel = when (ticketStatus) {
        TicketStatus.WAITING -> "Waiting in Queue"
        TicketStatus.SERVING -> "Now Serving"
        TicketStatus.COMPLETED -> "Completed"
        TicketStatus.CANCELLED -> "Cancelled"
    }
    val dateLabel = timestampMillis?.let { millis ->
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(Date(millis))
    }

    return buildString {
        appendLine("QueueMe Digital Receipt")
        appendLine("-------------------------")
        appendLine("Shop: $cleanShop")
        appendLine("Token: $formattedToken")
        appendLine("Customer: $cleanCustomer")
        appendLine("Items: $cleanService (Qty: $formattedQty)")
        if (discountAmount > 0.0 && coinsRedeemed > 0L) {
            val gross = if (originalPrice > 0.0) originalPrice else (totalPrice + discountAmount)
            appendLine("Subtotal: ${formatCurrency(gross, locale)}")
            appendLine("Coins Discount ($coinsRedeemed coins): -${formatCurrency(discountAmount, locale)}")
            appendLine("Total: ${formatCurrency(totalPrice, locale)}")
        } else if (totalPrice > 0.0) {
            appendLine("Total: ${formatCurrency(totalPrice, locale)}")
        }
        appendLine("Payment: $paymentLabel")
        appendLine("Status: $statusLabel")
        if (customerNote.isNotBlank()) {
            appendLine("Note: ${customerNote.trim()}")
        }
        if (!dateLabel.isNullOrBlank()) {
            appendLine("Time: $dateLabel")
        }
        append("-------------------------")
    }
}

fun QueueTicketEntity.toShareableReceipt(
    shopName: String,
    locale: Locale = Locale.getDefault()
): String = formatTicketReceipt(
    shopName = shopName,
    formattedToken = formattedToken,
    customerName = customerName,
    serviceSummary = serviceName,
    totalQuantity = totalQuantity,
    totalPrice = totalPrice,
    paymentStatus = ticketPaymentStatus,
    paymentMethod = ticketPaymentMethod,
    ticketStatus = ticketStatus,
    customerNote = customerNote,
    timestampMillis = (completedAt ?: servingStartedAt ?: joinedAt)?.toDate()?.time,
    locale = locale,
    originalPrice = originalPrice,
    discountAmount = discountAmount,
    coinsRedeemed = coinsRedeemed
)

fun TicketHistoryEntity.toShareableReceipt(
    locale: Locale = Locale.getDefault()
): String = formatTicketReceipt(
    shopName = shopName,
    formattedToken = formattedToken,
    customerName = customerName,
    serviceSummary = serviceName,
    totalQuantity = totalQuantity,
    totalPrice = totalPrice,
    paymentStatus = ticketPaymentStatus,
    paymentMethod = ticketPaymentMethod,
    ticketStatus = ticketStatus,
    customerNote = customerNote,
    timestampMillis = (updatedAt ?: joinedAt)?.toDate()?.time,
    locale = locale,
    originalPrice = originalPrice,
    discountAmount = discountAmount,
    coinsRedeemed = coinsRedeemed
)

fun launchShareReceiptChooser(
    context: Context,
    receiptText: String,
    subject: String = "QueueMe Ticket Receipt"
) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, receiptText)
    }
    val chooser = Intent.createChooser(sendIntent, "Share Ticket Receipt")
    if (context !is android.app.Activity) {
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
