package com.example.ui.provider

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.billing.ShopBillingUiState
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.QueueTicketEntity
import com.example.ui.theme.*
import com.example.util.formatCurrency

@Composable
fun TicketPaymentChip(
    ticket: QueueTicketEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPaid = ticket.ticketPaymentStatus == PaymentStatus.PAID
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (isPaid) Emerald100 else Amber100,
        modifier = modifier
            .heightIn(min = 36.dp)
            .testTag("payment_chip_${ticket.formattedToken}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isPaid) Icons.Default.CheckCircle else Icons.Default.Payments,
                contentDescription = if (isPaid) "Paid" else "Confirm payment",
                tint = if (isPaid) Emerald600 else Amber700,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = buildString {
                    if (isPaid) {
                        append("Paid • ${ticket.ticketPaymentMethod.displayLabel()}")
                    } else {
                        append("Unpaid")
                        if (ticket.totalPrice > 0.0) {
                            append(" • ${formatCurrency(ticket.totalPrice)}")
                        }
                        append(" • Tap to Confirm")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isPaid) Emerald600 else Amber700
            )
        }
    }
}

@Composable
fun TicketPaymentDialog(
    ticket: QueueTicketEntity,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSelectPayment: (PaymentStatus, PaymentMethod) -> Unit
) {
    val isCurrentlyPaid = ticket.ticketPaymentStatus == PaymentStatus.PAID

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("ticket_payment_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Confirm Counter Payment",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${ticket.formattedToken} • ${ticket.customerName}" +
                                if (ticket.totalPrice > 0.0) " • ${formatCurrency(ticket.totalPrice)}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (ticket.discountAmount > 0.0 && ticket.coinsRedeemed > 0L) {
                    val grossTotal = if (ticket.originalPrice > 0.0) {
                        ticket.originalPrice
                    } else {
                        ticket.totalPrice + ticket.discountAmount
                    }
                    Surface(
                        color = Emerald100.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Game Coins Applied (${ticket.coinsRedeemed} coins)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Emerald600
                            )
                            Text(
                                text = "Subtotal ${formatCurrency(grossTotal)} − Discount ${formatCurrency(ticket.discountAmount)} = Due ${formatCurrency(ticket.totalPrice)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate700
                            )
                        }
                    }
                }

                Text(
                    text = "Select how the customer paid at the counter:",
                    style = MaterialTheme.typography.labelMedium,
                    color = Slate700,
                    fontWeight = FontWeight.SemiBold
                )

                PaymentMethodOptionRow(
                    label = "Cash",
                    subtitle = "Physical cash collected at desk",
                    icon = Icons.Default.Payments,
                    selected = isCurrentlyPaid && ticket.ticketPaymentMethod == PaymentMethod.CASH,
                    enabled = !isSaving,
                    onClick = { onSelectPayment(PaymentStatus.PAID, PaymentMethod.CASH) },
                    modifier = Modifier.testTag("pay_method_CASH")
                )

                PaymentMethodOptionRow(
                    label = "Card",
                    subtitle = "Debit / credit card terminal",
                    icon = Icons.Default.CreditCard,
                    selected = isCurrentlyPaid && ticket.ticketPaymentMethod == PaymentMethod.CARD,
                    enabled = !isSaving,
                    onClick = { onSelectPayment(PaymentStatus.PAID, PaymentMethod.CARD) },
                    modifier = Modifier.testTag("pay_method_CARD")
                )

                PaymentMethodOptionRow(
                    label = "UPI",
                    subtitle = "Instant UPI / QR transfer",
                    icon = Icons.Default.QrCode2,
                    selected = isCurrentlyPaid && ticket.ticketPaymentMethod == PaymentMethod.UPI,
                    enabled = !isSaving,
                    onClick = { onSelectPayment(PaymentStatus.PAID, PaymentMethod.UPI) },
                    modifier = Modifier.testTag("pay_method_UPI")
                )

                if (isCurrentlyPaid) {
                    OutlinedButton(
                        onClick = { onSelectPayment(PaymentStatus.UNPAID, PaymentMethod.NONE) },
                        enabled = !isSaving,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose500),
                        border = BorderStroke(1.dp, Rose500),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pay_method_UNPAID")
                    ) {
                        Text("Revert to Unpaid", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentMethodOptionRow(
    label: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Emerald100 else Slate50,
        border = BorderStroke(1.5.dp, if (selected) Emerald500 else Slate200),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (selected) Emerald500 else Amber100),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) Color.White else Amber700,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Slate900
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate600
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = Emerald600
                )
            } else {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = Slate400
                )
            }
        }
    }
}

@Composable
fun CompleteUnpaidTicketDialog(
    ticket: QueueTicketEntity,
    onDismiss: () -> Unit,
    onCompleteWithMethod: (PaymentMethod?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Payments,
                contentDescription = null,
                tint = Amber600
            )
        },
        title = {
            Text(
                text = "Collect ${formatCurrency(ticket.totalPrice)} Before Done?",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${ticket.formattedToken} (${ticket.customerName}) is still marked Unpaid. Confirm how they paid or complete without marking paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600
                )
                if (ticket.discountAmount > 0.0 && ticket.coinsRedeemed > 0L) {
                    val grossTotal = if (ticket.originalPrice > 0.0) {
                        ticket.originalPrice
                    } else {
                        ticket.totalPrice + ticket.discountAmount
                    }
                    Surface(
                        color = Emerald100.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Coins Discount: -${formatCurrency(ticket.discountAmount)} (${ticket.coinsRedeemed} coins off ${formatCurrency(grossTotal)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Emerald600,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PaymentMethod.entries.filter { it != PaymentMethod.NONE }.forEach { method ->
                        FilledTonalButton(
                            onClick = { onCompleteWithMethod(method) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("complete_and_pay_${method.name}")
                        ) {
                            Text(method.displayLabel(), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = { onCompleteWithMethod(null) },
                modifier = Modifier.testTag("complete_leave_unpaid_button")
            ) {
                Text("Done (Unpaid)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun UnlockShopSlotDialog(
    usedShops: Int,
    maxShopsAllowed: Int,
    subscriptionActive: Boolean = false,
    hasPausedExtraShops: Boolean = false,
    billingState: ShopBillingUiState,
    onDismiss: () -> Unit,
    onRetryLoadProduct: () -> Unit,
    onPurchaseClick: () -> Unit
) {
    val isPlanActive = subscriptionActive || billingState.isSubscribed
    val priceDisplay = billingState.formattedPriceWithPeriod ?: billingState.formattedPrice

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("unlock_shop_slot_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (isPlanActive) Emerald100 else Amber100),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlanActive) Icons.Default.Verified else Icons.Default.AddBusiness,
                                contentDescription = null,
                                tint = if (isPlanActive) Emerald600 else Amber700
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = when {
                                    isPlanActive -> "2-Shop Pro Active"
                                    hasPausedExtraShops -> "Resubscribe to Reopen"
                                    else -> "Unlock 2nd Shop"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "$usedShops / $maxShopsAllowed active shop slot(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPlanActive) Emerald600 else Amber700,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !billingState.isPurchasing,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Surface(
                    color = Slate50,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = billingState.productTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                        Text(
                            text = when {
                                isPlanActive ->
                                    "Your 2-Shop Pro subscription is active, allowing up to 2 shops simultaneously. If cancelled or expired, your extra shop pauses safely without losing data until you resubscribe."
                                hasPausedExtraShops ->
                                    "Your 2-Shop Pro subscription is inactive, so your extra shop above 1 is paused with all services, codes, and history preserved. Resubscribe via Google Play to reopen it."
                                else ->
                                    "Your first shop is always free. Subscribe via Google Play to run up to 2 active shops simultaneously. If cancelled or expired, extra shops pause safely until you resubscribe."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                        if (priceDisplay != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Surface(
                                color = Emerald100,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Google Play Plan: $priceDisplay (Up to 2 Shops)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Emerald600,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (billingState.statusMessage != null) {
                    Surface(
                        color = Amber100,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = billingState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber700,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (billingState.errorMessage != null) {
                    Surface(
                        color = Rose500.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("billing_error_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = billingState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = Rose500
                            )
                            TextButton(
                                onClick = onRetryLoadProduct,
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("Refresh Google Play Store", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !billingState.isPurchasing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Close")
                    }

                    if (isPlanActive) {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald600,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("subscription_active_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Active (2/2 Shops)",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Button(
                            onClick = onPurchaseClick,
                            enabled = !billingState.isPurchasing && !billingState.isLoadingProduct,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Slate900,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("purchase_extra_shop_button")
                        ) {
                            if (billingState.isPurchasing || billingState.isLoadingProduct) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.WorkspacePremium,
                                    contentDescription = null,
                                    tint = Amber500,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = priceDisplay?.let { "Subscribe ($it)" }
                                        ?: if (hasPausedExtraShops) "Resubscribe" else "Subscribe",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
