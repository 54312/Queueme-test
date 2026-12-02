package com.example.ui.customer

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import com.example.ads.AdMobBannerSlot
import com.example.ads.QueueAdManager
import com.example.data.model.COINS_PER_CURRENCY_UNIT
import com.example.data.model.PaymentStatus
import com.example.data.model.QueueTicketEntity
import com.example.data.model.ServiceEntity
import com.example.data.model.ShopEntity
import com.example.data.model.TicketHistoryEntity
import com.example.data.model.TicketStatus
import com.example.data.model.WalletEntity
import com.example.data.model.WalletTransactionEntity
import com.example.data.model.WalletTransactionType
import com.example.data.model.computeCoinDiscount
import com.example.data.model.formatQuantityNumber
import com.example.data.model.formatQuantityWithUnit
import com.example.data.model.parseQuantityInput
import com.example.data.model.roundQuantity
import com.example.ui.CustomerUiState
import com.example.ui.QueueViewModel
import com.example.ui.theme.*
import com.example.util.GoogleQrScanner
import com.example.util.formatCurrency
import com.example.util.launchShareReceiptChooser
import com.example.util.toShareableReceipt
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class CustomerDiscoverySection {
    DISCOVER,
    HISTORY
}

@Composable
fun CustomerScreen(
    viewModel: QueueViewModel,
    adManager: QueueAdManager? = null,
    notificationsGranted: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    defaultCustomerName: String = "",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val customerState by viewModel.customerState.collectAsState()
    val allShops by viewModel.allShops.collectAsState()
    var isScannerDialogOpen by remember { mutableStateOf(false) }

    val launchScanner = {
        val activity = context as? Activity
        if (activity != null) {
            GoogleQrScanner.scan(
                activity = activity,
                onSuccess = { code ->
                    viewModel.searchShopByCode(code)
                },
                onCancelled = {
                    // User cancelled the Google Play code scanner overlay
                },
                onFailure = {
                    // Google Play Services unavailable or error; fall back to in-app CameraScannerScreen
                    isScannerDialogOpen = true
                }
            )
        } else {
            isScannerDialogOpen = true
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (isScannerDialogOpen) {
            CameraScannerScreen(
                shops = allShops,
                onCodeScanned = { code ->
                    isScannerDialogOpen = false
                    viewModel.searchShopByCode(code)
                },
                onBack = {
                    isScannerDialogOpen = false
                }
            )
        } else if (customerState.activeTicket != null) {
            val active = customerState.activeTicket!!
            val shopName = viewModel.resolveShopName(active.shopId)
            ActiveTicketView(
                ticket = active,
                shopName = shopName,
                peopleAhead = customerState.peopleAhead,
                notificationsGranted = notificationsGranted,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onShareReceipt = {
                    launchShareReceiptChooser(
                        context = context,
                        receiptText = active.toShareableReceipt(shopName),
                        subject = "QueueMe Ticket ${active.formattedToken}"
                    )
                },
                onLeaveQueue = { viewModel.leaveCustomerQueue() },
                onTestAudio = {
                    viewModel.speechManager.announceDone(active.formattedToken, active.customerName)
                }
            )
        } else {
            CustomerDiscoveryView(
                customerState = customerState,
                allShops = allShops,
                adManager = adManager,
                defaultCustomerName = defaultCustomerName,
                onCodeChange = { viewModel.searchShopByCode(it) },
                onSelectShop = { viewModel.selectShopForCustomer(it) },
                onDismissLookup = { viewModel.clearCustomerSearch() },
                onOpenScanner = { launchScanner() },
                onRefreshHistory = { viewModel.refreshCustomerHistory() },
                onShareHistoryReceipt = { item ->
                    launchShareReceiptChooser(
                        context = context,
                        receiptText = item.toShareableReceipt(),
                        subject = "QueueMe Receipt ${item.formattedToken}"
                    )
                },
                onJoin = { shop, name, phone, note, selectedItems, useCoins ->
                    viewModel.joinQueue(shop, name, phone, note, selectedItems, useCoins)
                }
            )
        }
    }
}

@Composable
fun ActiveTicketView(
    ticket: QueueTicketEntity,
    shopName: String = "QueueMe Shop",
    peopleAhead: Int,
    notificationsGranted: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    onShareReceipt: () -> Unit = {},
    onLeaveQueue: () -> Unit,
    onTestAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isServing = ticket.ticketStatus == TicketStatus.SERVING
    var showLeaveConfirmDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))

            // Status Pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(30.dp))
                    .background(if (isServing) Emerald100 else Amber100)
                    .border(1.dp, if (isServing) Emerald500 else Amber500, RoundedCornerShape(30.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isServing) Emerald600 else Amber600)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isServing) "IT'S YOUR TURN NOW!" else "YOU ARE IN LINE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isServing) Emerald600 else Amber700,
                        letterSpacing = 1.sp
                    )
                }
            }
        }

        // Hero Digital Token Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Slate900),
                shape = RoundedCornerShape(28.dp),
                elevation = CardDefaults.cardElevation(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(2.dp, if (isServing) Emerald500 else Slate700, RoundedCornerShape(28.dp))
                    .testTag("active_ticket_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "YOUR QUEUE NUMBER",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate400,
                        letterSpacing = 1.5.sp
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = ticket.formattedToken,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 54.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isServing) Emerald500 else Amber500,
                        letterSpacing = 2.sp
                    )

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = ticket.customerName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = Slate800, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(14.dp))

                    // Wait metrics row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "AHEAD OF YOU",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isServing) "0 (You!)" else "$peopleAhead people",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isServing) Emerald500 else Color.White
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(40.dp)
                                .background(Slate800)
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "EST. WAIT TIME",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isServing) "Ready!" else "~${ticket.estimatedWaitMinutes} mins",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isServing) Emerald500 else Amber500
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Booked Service info pill
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Slate800)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Emerald500,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = ticket.serviceName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Slate200,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (ticket.totalPrice > 0.0 || ticket.discountAmount > 0.0) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatCurrency(ticket.totalPrice),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Amber500
                                )
                            }
                        }

                        if (ticket.discountAmount > 0.0 && ticket.coinsRedeemed > 0L) {
                            val grossPrice = if (ticket.originalPrice > 0.0) {
                                ticket.originalPrice
                            } else {
                                ticket.totalPrice + ticket.discountAmount
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Coins Discount (${ticket.coinsRedeemed} coins)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Emerald500
                                )
                                Text(
                                    text = "-${formatCurrency(ticket.discountAmount)} off ${formatCurrency(grossPrice)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Emerald500
                                )
                            }
                        }

                        if (ticket.customerNote.isNotBlank()) {
                            HorizontalDivider(color = Slate700, thickness = 1.dp)
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("active_ticket_customer_note")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = "Your note for owner",
                                    tint = Amber500,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Note: ${ticket.customerNote}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Slate200
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val isTicketPaid = ticket.ticketPaymentStatus == PaymentStatus.PAID
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isTicketPaid) Emerald600.copy(alpha = 0.18f) else Slate800)
                            .border(
                                1.dp,
                                if (isTicketPaid) Emerald500 else Amber500.copy(alpha = 0.6f),
                                RoundedCornerShape(12.dp)
                            )
                            .padding(12.dp)
                            .testTag("active_ticket_payment_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (isTicketPaid) Icons.Default.CheckCircle else Icons.Default.Payments,
                                contentDescription = "Payment Status",
                                tint = if (isTicketPaid) Emerald500 else Amber500,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (isTicketPaid) {
                                        "Paid via ${ticket.ticketPaymentMethod.displayLabel()}"
                                    } else {
                                        "Pay at Counter • Unpaid"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isTicketPaid) Emerald500 else Amber500
                                )
                                if (!isTicketPaid) {
                                    Text(
                                        text = "Pay Cash, Card, or UPI at the counter when called",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Slate400
                                    )
                                }
                            }
                        }
                        if (ticket.totalPrice > 0.0) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatCurrency(ticket.totalPrice),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // ANIMATED 3D ISOMETRIC QUEUE VISUALIZATION
        item {
            Animated3DQueueCard(
                peopleAhead = peopleAhead,
                isServing = isServing,
                customerToken = ticket.formattedToken
            )
        }

        // Live Audio Alert Notice
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Slate100),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Amber100),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Campaign,
                            contentDescription = "Speaker",
                            tint = Amber600,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio Announcement Active",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                        Text(
                            text = "When called, your device will speak: \"It's done bro!\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    FilledTonalButton(
                        onClick = onTestAudio,
                        modifier = Modifier.testTag("preview_audio_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Preview", fontSize = 12.sp)
                    }
                }
            }
        }

        // Local Turn-Approaching Alert Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (notificationsGranted) Emerald100.copy(alpha = 0.55f) else Amber50
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (notificationsGranted) Emerald500.copy(alpha = 0.4f) else Amber500.copy(alpha = 0.5f),
                        RoundedCornerShape(18.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (notificationsGranted) Emerald100 else Amber100),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (notificationsGranted) {
                                Icons.Default.NotificationsActive
                            } else {
                                Icons.Default.NotificationsOff
                            },
                            contentDescription = "Turn Alerts",
                            tint = if (notificationsGranted) Emerald600 else Amber700,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (notificationsGranted) "Turn-Approaching Alerts On" else "Enable Turn-Approaching Alerts",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                        Text(
                            text = if (notificationsGranted) {
                                "You'll get a local alert at $shopName when 1 person is ahead and when called."
                            } else {
                                "Allow notifications so you don't miss when your turn is 1 away."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                    }
                    if (!notificationsGranted) {
                        Spacer(modifier = Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = onRequestNotificationPermission,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("enable_turn_alerts_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Action: Share Digital Receipt
        item {
            FilledTonalButton(
                onClick = onShareReceipt,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("share_active_receipt_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(imageVector = Icons.Default.Share, contentDescription = "Share Receipt", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Share Ticket Receipt", fontWeight = FontWeight.Bold)
            }
        }

        // Action: Leave Queue
        item {
            OutlinedButton(
                onClick = { showLeaveConfirmDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("leave_queue_button"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose500),
                border = androidx.compose.foundation.BorderStroke(1.dp, Rose500),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Leave Queue")
            }
        }
    }

    // Leave Queue Confirmation Dialog
    if (showLeaveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirmDialog = false },
            title = { Text("Leave the Queue?") },
            text = { Text("You will lose your position (#${ticket.formattedToken}) in line.") },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveConfirmDialog = false
                        onLeaveQueue()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500),
                    modifier = Modifier.testTag("confirm_leave_queue_button")
                ) {
                    Text("Yes, Leave")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showLeaveConfirmDialog = false }) {
                    Text("Stay in Line")
                }
            }
        )
    }
}

/**
 * Animated 3D Isometric Queue Visualization
 * Renders a futuristic isometric perspective of the queue line leading to a service counter.
 */
@Composable
fun Animated3DQueueCard(
    peopleAhead: Int,
    isServing: Boolean,
    customerToken: String,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "queue3d")
    val pulseAnim by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val bounceAnim by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bounce"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = Slate950),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(4.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Slate800, RoundedCornerShape(22.dp))
            .testTag("animated_3d_queue_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Amber500)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "LIVE 3D QUEUE VIEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Amber500,
                        letterSpacing = 1.sp
                    )
                }

                Text(
                    text = if (isServing) "At the Counter" else "Step ${peopleAhead + 1} in Line",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Isometric Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF090D16))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // 1. Draw 3D Isometric Floor Grid
                    drawIsometricFloor(w, h)

                    // 2. Draw Service Counter Desk at Top Right
                    val deskX = w * 0.78f
                    val deskY = h * 0.38f
                    drawServiceDesk(deskX, deskY)

                    // 3. Draw Avatars along isometric path
                    // Total visible spots in queue line (max 5)
                    val totalSlots = 5
                    val userSlotIndex = if (isServing) 0 else (peopleAhead).coerceIn(1, 4)

                    // Path nodes from desk (slot 0) along diagonal left downwards
                    for (i in 0 until totalSlots) {
                        val progress = i.toFloat() / (totalSlots - 1)
                        val slotX = deskX - progress * (w * 0.62f)
                        val slotY = deskY + progress * (h * 0.50f)

                        val isUser = (i == userSlotIndex)
                        val isBeingServed = (i == 0)

                        // Draw floor shadow
                        drawCircle(
                            color = Color(0x66000000),
                            radius = if (isUser) 18f * pulseAnim else 14f,
                            center = Offset(slotX, slotY + 12f)
                        )

                        if (isUser) {
                            // Pulsing Target Ring for User
                            drawCircle(
                                color = Amber500.copy(alpha = 0.35f),
                                radius = 24f * pulseAnim,
                                center = Offset(slotX, slotY + 12f)
                            )
                            drawCircle(
                                color = Amber500,
                                radius = 16f,
                                center = Offset(slotX, slotY + 12f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
                            )
                        }

                        // 3D Avatar Body
                        val bob = if (isUser) -bounceAnim else (sin(i * 1.5).toFloat() * 3f)
                        val avatarCenterY = slotY - 14f + bob

                        // Body capsule
                        val bodyColor = if (isUser) Amber500 else if (isBeingServed) Emerald500 else Color(0xFF64748B)
                        drawRoundRect(
                            color = bodyColor,
                            topLeft = Offset(slotX - 10f, avatarCenterY),
                            size = Size(20f, 24f),
                            cornerRadius = CornerRadius(10f, 10f)
                        )

                        // Head sphere
                        drawCircle(
                            color = if (isUser) Amber100 else Color(0xFFE2E8F0),
                            radius = 9f,
                            center = Offset(slotX, avatarCenterY - 11f)
                        )

                        // 3D Depth Highlight
                        drawCircle(
                            color = Color.White.copy(alpha = 0.6f),
                            radius = 3f,
                            center = Offset(slotX - 3f, avatarCenterY - 14f)
                        )
                    }
                }

                // Overlay Tag for "YOU"
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Slate900.copy(alpha = 0.9f))
                        .border(1.dp, Amber500, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Amber500))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isServing) "YOU (Serving Now!)" else "YOU ($customerToken)",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawIsometricFloor(w: Float, h: Float) {
    val floorPath = Path().apply {
        moveTo(w * 0.10f, h * 0.70f)
        lineTo(w * 0.50f, h * 0.15f)
        lineTo(w * 0.95f, h * 0.45f)
        lineTo(w * 0.55f, h * 0.95f)
        close()
    }
    drawPath(
        path = floorPath,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFF131D31), Color(0xFF0F172A)),
            start = Offset(w * 0.1f, h * 0.15f),
            end = Offset(w * 0.9f, h * 0.95f)
        )
    )

    // Grid lines for depth
    for (step in 1..4) {
        val frac = step / 5f
        drawLine(
            color = Color(0x2294A3B8),
            start = Offset(w * 0.10f + frac * (w * 0.40f), h * 0.70f - frac * (h * 0.55f)),
            end = Offset(w * 0.55f + frac * (w * 0.40f), h * 0.95f - frac * (h * 0.50f)),
            strokeWidth = 1.5f
        )
    }
}

private fun DrawScope.drawServiceDesk(x: Float, y: Float) {
    // 3D Counter Block
    val deskWidth = 50f
    val deskHeight = 30f

    // Counter Top
    val deskTop = Path().apply {
        moveTo(x, y - 10f)
        lineTo(x + deskWidth * 0.6f, y - 20f)
        lineTo(x + deskWidth, y - 5f)
        lineTo(x + deskWidth * 0.4f, y + 5f)
        close()
    }
    drawPath(deskTop, Color(0xFF10B981))

    // Counter Front
    val deskFront = Path().apply {
        moveTo(x + deskWidth * 0.4f, y + 5f)
        lineTo(x + deskWidth, y - 5f)
        lineTo(x + deskWidth, y + deskHeight - 5f)
        lineTo(x + deskWidth * 0.4f, y + deskHeight + 5f)
        close()
    }
    drawPath(deskFront, Color(0xFF059669))

    // Attendant Avatar behind desk
    drawCircle(color = Color(0xFFF1F5F9), radius = 8f, center = Offset(x + deskWidth * 0.5f, y - 28f))
    drawRoundRect(
        color = Color(0xFF334155),
        topLeft = Offset(x + deskWidth * 0.5f - 8f, y - 20f),
        size = Size(16f, 12f),
        cornerRadius = CornerRadius(4f, 4f)
    )
}

@Composable
fun CustomerDiscoveryView(
    customerState: CustomerUiState,
    allShops: List<ShopEntity>,
    adManager: QueueAdManager? = null,
    defaultCustomerName: String,
    onCodeChange: (String) -> Unit,
    onSelectShop: (ShopEntity) -> Unit,
    onOpenScanner: () -> Unit,
    onDismissLookup: () -> Unit = {},
    onRefreshHistory: () -> Unit = {},
    onShareHistoryReceipt: (TicketHistoryEntity) -> Unit = {},
    onJoin: (
        shop: ShopEntity,
        customerName: String,
        customerPhone: String,
        customerNote: String,
        selectedItems: List<Pair<ServiceEntity, Double>>,
        useCoins: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var manualCodeInput by remember { mutableStateOf(customerState.enteredCode) }
    var selectedShopForBooking by remember { mutableStateOf<ShopEntity?>(customerState.lookupShop) }
    var selectedSection by remember { mutableStateOf(CustomerDiscoverySection.DISCOVER) }
    var isWalletDialogOpen by remember { mutableStateOf(false) }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(customerState.lookupShop) {
        selectedShopForBooking = customerState.lookupShop
    }

    // Debounce 4-5 digit entry so typing a 5th/6th digit isn't interrupted by an early 4-digit match
    LaunchedEffect(manualCodeInput) {
        if (manualCodeInput.length in 4..5 && manualCodeInput != customerState.lookupShop?.shortCode) {
            delay(650L)
            onCodeChange(manualCodeInput)
        } else if (manualCodeInput.length == 6 && manualCodeInput != customerState.lookupShop?.shortCode) {
            onCodeChange(manualCodeInput)
        }
    }

    LaunchedEffect(selectedSection) {
        if (selectedSection == CustomerDiscoverySection.HISTORY) {
            onRefreshHistory()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Browse / History Switcher Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedSection == CustomerDiscoverySection.DISCOVER,
                    onClick = { selectedSection = CustomerDiscoverySection.DISCOVER },
                    label = { Text("Discover Shops", fontWeight = FontWeight.Bold) },
                    leadingIcon = {
                        Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("customer_tab_discover")
                )
                FilterChip(
                    selected = selectedSection == CustomerDiscoverySection.HISTORY,
                    onClick = { selectedSection = CustomerDiscoverySection.HISTORY },
                    label = {
                        Text(
                            text = "History (${customerState.ticketHistory.size})",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("customer_tab_history")
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (selectedSection == CustomerDiscoverySection.DISCOVER) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Central Game Coins Wallet Pill
                    item {
                        CustomerCoinsWalletCard(
                            wallet = customerState.wallet,
                            onClick = { isWalletDialogOpen = true }
                        )
                    }

                    // Quick Code & Scan Card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(24.dp),
                            elevation = CardDefaults.cardElevation(2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Slate200, RoundedCornerShape(24.dp))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp)
                            ) {
                                Text(
                                    text = "Join a Shop Queue",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Enter the 4–6 digit code from the counter or scan QR code",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Slate600
                                )

                                Spacer(modifier = Modifier.height(18.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = manualCodeInput,
                                        onValueChange = { input ->
                                            val digits = input.filter(Char::isDigit)
                                            if (digits.length <= 6) {
                                                manualCodeInput = digits
                                            }
                                        },
                                        placeholder = { Text("Code (e.g. 4821)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Done
                                        ),
                                        keyboardActions = KeyboardActions(onDone = { onCodeChange(manualCodeInput) }),
                                        leadingIcon = {
                                            Icon(imageVector = Icons.Default.Pin, contentDescription = null, tint = Amber600)
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("shop_code_input")
                                    )

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Button(
                                        onClick = { onCodeChange(manualCodeInput) },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Slate900,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .height(56.dp)
                                            .testTag("submit_code_button")
                                    ) {
                                        Text("Find", color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                }

                                if (customerState.searchError != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = customerState.searchError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Rose500
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedButton(
                                    onClick = onOpenScanner,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("scan_qr_button")
                                ) {
                                    Icon(imageVector = Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Scan Shop QR Code")
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Nearby Active Shops",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${allShops.size} live",
                                style = MaterialTheme.typography.labelMedium,
                                color = Emerald600,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (allShops.isEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Storefront,
                                        contentDescription = null,
                                        tint = Slate400,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "No Active Shops Live Yet",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Slate700
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Ask a shop owner for their 4–6 digit code / QR, or switch to Shop Owner mode to register a live shop.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Slate600,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        items(allShops) { shop ->
                            ShopCardItem(
                                shop = shop,
                                nowMillis = nowMillis,
                                onClick = {
                                    onSelectShop(shop)
                                    selectedShopForBooking = shop
                                }
                            )
                        }
                    }
                }
            } else {
                CustomerHistoryList(
                    historyItems = customerState.ticketHistory,
                    isSyncing = customerState.isSyncingHistory,
                    onRefresh = onRefreshHistory,
                    onShareReceipt = onShareHistoryReceipt
                )
            }
        }

        if (adManager != null) {
            AdMobBannerSlot(adManager = adManager)
        }
    }

    if (selectedShopForBooking != null) {
        JoinQueueModal(
            shop = selectedShopForBooking!!,
            services = customerState.lookupServices,
            walletBalance = customerState.wallet.coinBalance,
            defaultCustomerName = defaultCustomerName,
            onDismiss = {
                selectedShopForBooking = null
                onDismissLookup()
            },
            onConfirmJoin = { name, phone, note, selectedItems, useCoins ->
                val s = selectedShopForBooking!!
                selectedShopForBooking = null
                onJoin(s, name, phone, note, selectedItems, useCoins)
            }
        )
    }

    if (isWalletDialogOpen) {
        CoinsWalletDialog(
            wallet = customerState.wallet,
            transactions = customerState.walletTransactions,
            onDismiss = { isWalletDialogOpen = false }
        )
    }
}

@Composable
private fun CustomerHistoryList(
    historyItems: List<TicketHistoryEntity>,
    isSyncing: Boolean,
    onRefresh: () -> Unit,
    onShareReceipt: (TicketHistoryEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("customer_history_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Your Queue Receipts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                    onClick = onRefresh,
                    enabled = !isSyncing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("refresh_history_button")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync History", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text("Sync Status")
                }
            }
        }

        if (historyItems.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Bookings Yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Slate700
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Your digital queue tokens and shareable receipts will appear here after you join a queue.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(historyItems, key = { it.id }) { item ->
                val isCompleted = item.ticketStatus == TicketStatus.COMPLETED
                val isServing = item.ticketStatus == TicketStatus.SERVING
                val isCancelled = item.ticketStatus == TicketStatus.CANCELLED
                val isPaid = item.ticketPaymentStatus == PaymentStatus.PAID
                val statusLabel = when (item.ticketStatus) {
                    TicketStatus.WAITING -> "Waiting"
                    TicketStatus.SERVING -> "Serving"
                    TicketStatus.COMPLETED -> "Completed"
                    TicketStatus.CANCELLED -> "Cancelled"
                }
                val statusBg = when {
                    isCompleted || isServing -> Emerald100
                    isCancelled -> Color(0xFFFEE2E2)
                    else -> Amber100
                }
                val statusFg = when {
                    isCompleted || isServing -> Emerald600
                    isCancelled -> Rose500
                    else -> Amber700
                }
                val dateLabel = remember(item.joinedAt, item.updatedAt) {
                    val date = (item.updatedAt ?: item.joinedAt)?.toDate() ?: Date()
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
                        .format(date)
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(18.dp))
                        .testTag("history_card_${item.formattedToken}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Slate900)
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = item.formattedToken,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp,
                                        color = Amber500
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = item.shopName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dateLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Slate400
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = statusBg
                            ) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = statusFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = buildString {
                                append(item.serviceName)
                                if (item.totalQuantity > 0.0 && (item.totalQuantity > 1.0 || item.totalQuantity % 1.0 != 0.0)) {
                                    val formattedQty = formatQuantityNumber(item.totalQuantity)
                                    if (item.totalQuantity % 1.0 == 0.0) {
                                        append(" ($formattedQty items)")
                                    } else {
                                        append(" (Qty: $formattedQty)")
                                    }
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate700,
                            fontWeight = FontWeight.Medium
                        )

                        if (item.discountAmount > 0.0 && item.coinsRedeemed > 0L) {
                            Text(
                                text = "Coins Saved: -${formatCurrency(item.discountAmount)} (${item.coinsRedeemed} coins redeemed)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Emerald600
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isPaid) Emerald100 else Slate100
                            ) {
                                Text(
                                    text = if (isPaid) {
                                        "Paid (${item.ticketPaymentMethod.displayLabel()})"
                                    } else {
                                        "Pay at Counter"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPaid) Emerald600 else Slate600,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            if (item.totalPrice > 0.0 || item.discountAmount > 0.0) {
                                Text(
                                    text = formatCurrency(item.totalPrice),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Slate900
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { onShareReceipt(item) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("share_receipt_${item.formattedToken}")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share Receipt", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share Receipt", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShopCardItem(
    shop: ShopEntity,
    nowMillis: Long = System.currentTimeMillis(),
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val withinHours = shop.isWithinWorkingHours(nowMillis)
    val isOpenNow = shop.acceptingQueue && withinHours
    val statusText = when {
        !shop.acceptingQueue -> "Paused"
        !withinHours -> "Closed"
        else -> "Open"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(1.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Slate200, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .testTag("shop_card_${shop.shortCode}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isOpenNow) Amber100 else Slate100),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = shop.shortCode,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (isOpenNow) Amber700 else Slate600
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = shop.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isOpenNow) Emerald100 else Color(0xFFFEE2E2),
                        modifier = Modifier.testTag("shop_status_badge_${shop.shortCode}")
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isOpenNow) Emerald600 else Rose500,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = shop.category,
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        tint = Slate400,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Avg ~${shop.averageWaitMinutesPerPerson} min / person",
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate600
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = "Working Hours",
                        tint = if (withinHours) Amber600 else Rose500,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = shop.formattedWorkingHours,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (withinHours) Slate600 else Rose500
                    )
                }
                if (shop.acceptsCoinDiscount) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Emerald100,
                        modifier = Modifier.testTag("shop_coins_badge_${shop.shortCode}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MonetizationOn,
                                contentDescription = null,
                                tint = Emerald600,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Accepts Coins • Up to ${shop.effectiveMaxCoinDiscountPercent}% off",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Emerald600
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = if (isOpenNow) "Join" else "View Hours",
                tint = Slate400
            )
        }
    }
}

@Composable
fun JoinQueueModal(
    shop: ShopEntity,
    services: List<ServiceEntity>,
    walletBalance: Long = 0L,
    defaultCustomerName: String = "",
    onDismiss: () -> Unit,
    onConfirmJoin: (
        name: String,
        phone: String,
        note: String,
        selectedItems: List<Pair<ServiceEntity, Double>>,
        useCoins: Boolean
    ) -> Unit
) {
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val withinWorkingHours = shop.isWithinWorkingHours(nowMillis)
    val isShopOpenNow = shop.acceptingQueue && withinWorkingHours

    var customerName by remember { mutableStateOf(defaultCustomerName) }
    var customerPhone by remember { mutableStateOf("") }
    var customerNote by remember { mutableStateOf("") }
    var useCoins by remember(shop.id) { mutableStateOf(false) }
    val itemQuantities = remember(shop.id) { mutableStateMapOf<String, Double>() }
    val itemQuantityTexts = remember(shop.id) { mutableStateMapOf<String, String>() }
    var nameError by remember { mutableStateOf<String?>(null) }
    var selectionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(shop.id, services) {
        val validIds = services.map { it.id }.toSet()
        itemQuantities.keys.filter { it !in validIds }.forEach {
            itemQuantities.remove(it)
            itemQuantityTexts.remove(it)
        }
        if (itemQuantities.isEmpty() && services.isNotEmpty()) {
            val firstId = services.first().id
            itemQuantities[firstId] = 1.0
            itemQuantityTexts[firstId] = "1"
        }
    }

    val selectedItems = services.mapNotNull { svc ->
        val qty = roundQuantity(itemQuantities[svc.id] ?: 0.0)
        if (qty > 0.0) svc to qty else null
    }
    val totalItemQuantitySum = roundQuantity(selectedItems.sumOf { it.second })
    val totalPrice = selectedItems.sumOf { (svc, qty) -> svc.price * qty }
    val totalDurationMinutes = selectedItems.sumOf { (svc, qty) ->
        if (svc.serviceUnit.isMeasurable) {
            svc.durationMinutes.toDouble()
        } else {
            svc.durationMinutes * qty
        }
    }.roundToInt()
    val hasMeasurableItems = selectedItems.any { it.first.serviceUnit.isMeasurable }
    val orderCountLabel = if (hasMeasurableItems) {
        "${selectedItems.size} item(s)"
    } else {
        "${formatQuantityNumber(totalItemQuantitySum)} item(s)"
    }
    val orderDetailSummary = if (hasMeasurableItems) {
        selectedItems.joinToString(" + ") { (svc, q) -> svc.serviceUnit.formatQuantityWithUnit(q) }
    } else {
        "${formatQuantityNumber(totalItemQuantitySum)} item(s)"
    }
    val coinQuote = remember(
        totalPrice,
        walletBalance,
        shop.acceptsCoinDiscount,
        shop.maxCoinDiscountPercent,
        shop.coinsPerCurrencyUnit
    ) {
        computeCoinDiscount(
            subtotal = totalPrice,
            coinBalance = walletBalance,
            acceptsCoinDiscount = shop.acceptsCoinDiscount,
            maxDiscountPercent = shop.effectiveMaxCoinDiscountPercent,
            coinsPerCurrencyUnit = shop.effectiveCoinsPerCurrencyUnit
        )
    }
    val effectiveUseCoins = useCoins && shop.acceptsCoinDiscount && coinQuote.coinsUsed > 0L && coinQuote.discountAmount > 0.0
    val netTotalPrice = if (effectiveUseCoins) coinQuote.finalPrice else totalPrice

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .testTag("join_queue_modal")
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = shop.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (isShopOpenNow) Emerald100 else Color(0xFFFEE2E2)
                                ) {
                                    Text(
                                        text = when {
                                            !shop.acceptingQueue -> "Paused"
                                            !withinWorkingHours -> "Closed"
                                            else -> "Open"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isShopOpenNow) Emerald600 else Rose500,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Code: ${shop.shortCode} • ${shop.category}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate600
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Working Hours",
                                    tint = if (withinWorkingHours) Amber600 else Rose500,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = shop.formattedWorkingHours,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (withinWorkingHours) Slate700 else Rose500,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                }

                if (!isShopOpenNow) {
                    item {
                        Surface(
                            color = Rose500.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shop_closed_booking_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.EventBusy,
                                    contentDescription = "Closed",
                                    tint = Rose500,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (!shop.acceptingQueue) {
                                            "Queue Currently Paused"
                                        } else {
                                            "Shop is Currently Closed"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Rose500
                                    )
                                    Text(
                                        text = if (!shop.acceptingQueue) {
                                            "The owner has temporarily paused new queue check-ins."
                                        } else {
                                            "Booking is only available during working hours (${shop.formattedWorkingHours})."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Slate700
                                    )
                                }
                            }
                        }
                    }
                }

                // Customer Details with STRICT NAME VALIDATION
                item {
                    Text(
                        text = "1. Enter Your Details (Required)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate700
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customerName,
                        onValueChange = {
                            customerName = it
                            if (it.trim().isNotBlank()) {
                                nameError = null
                            }
                        },
                        enabled = isShopOpenNow,
                        label = { Text("Your Name *") },
                        placeholder = { Text("e.g. Liam or Sarah") },
                        singleLine = true,
                        isError = nameError != null,
                        supportingText = {
                            if (nameError != null) {
                                Text(nameError!!, color = Rose500)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("customer_name_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customerPhone,
                        onValueChange = { customerPhone = it },
                        enabled = isShopOpenNow,
                        label = { Text("Mobile Phone (Optional)") },
                        placeholder = { Text("e.g. +1 555-0123") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("customer_phone_input")
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "2. Order Items & Quantity",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate700
                        )
                        if (selectedItems.isNotEmpty()) {
                            Text(
                                text = "$orderCountLabel selected",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Amber700
                            )
                        }
                    }
                    if (selectionError != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = selectionError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose500
                        )
                    }
                }

                if (services.isEmpty()) {
                    item {
                        Surface(
                            color = Slate50,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Standard walk-in queue check-in (no menu items listed yet).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate600,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                } else {
                    items(services, key = { it.id }) { svc ->
                        val qty = roundQuantity(itemQuantities[svc.id] ?: 0.0)
                        val qtyText = itemQuantityTexts[svc.id] ?: formatQuantityNumber(qty)
                        val stepAmount = svc.serviceUnit.stepAmount
                        val isSelected = qty > 0.0
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) Amber50 else Slate50
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.5.dp,
                                    if (isSelected) Amber500 else Slate200,
                                    RoundedCornerShape(12.dp)
                                )
                                .testTag("service_option_${svc.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = svc.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Slate900
                                        )
                                        Text(
                                            text = buildString {
                                                append("${svc.durationMinutes} mins • ${svc.formatPriceWithUnit(formatCurrency(svc.price))}")
                                                if (svc.description.isNotBlank()) {
                                                    append(" • ${svc.description}")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Slate600,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (isSelected && svc.price > 0.0) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = formatCurrency(svc.price * qty),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = Amber700
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    if (svc.serviceUnit.isMeasurable) {
                                        Text(
                                            text = "Enter in ${svc.serviceUnit.shortLabel}:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Slate600,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            if (qty > 0.0) {
                                                val nextQty = roundQuantity((qty - stepAmount).coerceAtLeast(0.0))
                                                itemQuantities[svc.id] = nextQty
                                                itemQuantityTexts[svc.id] = formatQuantityNumber(nextQty)
                                                selectionError = null
                                            }
                                        },
                                        enabled = isShopOpenNow && qty > 0.0,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("qty_minus_${svc.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.RemoveCircleOutline,
                                            contentDescription = "Decrease ${svc.name} quantity",
                                            tint = if (isShopOpenNow && qty > 0.0) Slate700 else Slate400
                                        )
                                    }

                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(
                                            1.dp,
                                            if (isSelected) Amber500 else Slate200
                                        ),
                                        modifier = Modifier.widthIn(min = 56.dp, max = 76.dp)
                                    ) {
                                        BasicTextField(
                                            value = qtyText,
                                            onValueChange = { rawInput ->
                                                val filtered = rawInput.replace(',', '.')
                                                val dotCount = filtered.count { it == '.' }
                                                val validChars = filtered.all { it.isDigit() || it == '.' }
                                                if (validChars && dotCount <= 1 && filtered.length <= 6) {
                                                    itemQuantityTexts[svc.id] = filtered
                                                    val parsed = parseQuantityInput(filtered)
                                                    if (parsed != null) {
                                                        itemQuantities[svc.id] = parsed
                                                        selectionError = null
                                                    }
                                                }
                                            },
                                            enabled = isShopOpenNow,
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSelected) Amber700 else Slate600,
                                                textAlign = TextAlign.Center
                                            ),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = if (svc.serviceUnit == com.example.data.model.ServiceUnit.ITEM) {
                                                    KeyboardType.Number
                                                } else {
                                                    KeyboardType.Decimal
                                                },
                                                imeAction = ImeAction.Done
                                            ),
                                            cursorBrush = SolidColor(Amber600),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                                .testTag("qty_value_${svc.id}")
                                        )
                                    }

                                    if (svc.serviceUnit.isMeasurable) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = svc.serviceUnit.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Slate700
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            if (qty < 999.0) {
                                                val nextQty = roundQuantity((qty + stepAmount).coerceAtMost(999.0))
                                                itemQuantities[svc.id] = nextQty
                                                itemQuantityTexts[svc.id] = formatQuantityNumber(nextQty)
                                                selectionError = null
                                            }
                                        },
                                        enabled = isShopOpenNow && qty < 999.0,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("qty_plus_${svc.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AddCircleOutline,
                                            contentDescription = "Increase ${svc.name} quantity",
                                            tint = if (isShopOpenNow) Amber600 else Slate400
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (selectedItems.isNotEmpty()) {
                        item {
                            Surface(
                                color = Slate100,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("order_summary_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "$orderDetailSummary • ~$totalDurationMinutes mins",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Slate700,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        if (effectiveUseCoins) {
                                            Text(
                                                text = formatCurrency(totalPrice),
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    textDecoration = TextDecoration.LineThrough
                                                ),
                                                color = Slate400
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = formatCurrency(netTotalPrice),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (effectiveUseCoins) Emerald600 else Amber700
                                        )
                                    }
                                    if (effectiveUseCoins) {
                                        Text(
                                            text = "Coins Discount: -${formatCurrency(coinQuote.discountAmount)} (${coinQuote.coinsUsed} coins)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Emerald600
                                        )
                                    }
                                }
                            }
                        }

                        if (shop.acceptsCoinDiscount && totalPrice > 0.0) {
                            item {
                                Surface(
                                    color = if (effectiveUseCoins) Emerald100.copy(alpha = 0.55f) else Amber50,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (effectiveUseCoins) Emerald500 else Amber500.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("use_coins_card")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MonetizationOn,
                                                    contentDescription = null,
                                                    tint = if (effectiveUseCoins) Emerald600 else Amber700,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "Use Game Coins",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Slate900
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = when {
                                                    walletBalance <= 0L ->
                                                        "Balance: 0 coins • Earn coins in connected games to unlock up to ${shop.effectiveMaxCoinDiscountPercent}% off."
                                                    coinQuote.coinsUsed <= 0L ->
                                                        "Balance: $walletBalance coins • Order too small to apply 1 coin."
                                                    else ->
                                                        "Apply ${coinQuote.coinsUsed} of $walletBalance coins to save ${formatCurrency(coinQuote.discountAmount)} (up to ${shop.effectiveMaxCoinDiscountPercent}% off)"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Slate700
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = effectiveUseCoins,
                                            enabled = isShopOpenNow && coinQuote.coinsUsed > 0L,
                                            onCheckedChange = { useCoins = it },
                                            modifier = Modifier.testTag("use_coins_switch")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Message / Note for Owner
                item {
                    Text(
                        text = "3. Message / Note for Owner (Optional)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate700
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customerNote,
                        onValueChange = { if (it.length <= 250) customerNote = it },
                        enabled = isShopOpenNow,
                        label = { Text("Special instructions or message") },
                        placeholder = { Text("e.g. Less spicy, extra napkins, or arrival note") },
                        minLines = 2,
                        maxLines = 3,
                        supportingText = {
                            Text(
                                text = "${customerNote.length}/250",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("customer_note_input")
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val trimmed = customerName.trim()
                            if (trimmed.isBlank()) {
                                nameError = "Please enter your name to join the queue"
                                return@Button
                            }
                            val hasInvalidQtyText = services.any { svc ->
                                val raw = itemQuantityTexts[svc.id]
                                raw != null && parseQuantityInput(raw) == null
                            }
                            if (hasInvalidQtyText) {
                                selectionError = "Enter a valid quantity between 0 and 999."
                                return@Button
                            }
                            if (services.isNotEmpty() && selectedItems.isEmpty()) {
                                selectionError = "Please choose at least 1 item or enter a positive quantity."
                                return@Button
                            }
                            onConfirmJoin(trimmed, customerPhone, customerNote.trim(), selectedItems, effectiveUseCoins)
                        },
                        enabled = isShopOpenNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White,
                            disabledContainerColor = Slate200,
                            disabledContentColor = Slate600
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("confirm_join_queue_button")
                    ) {
                        Icon(
                            imageVector = if (isShopOpenNow) Icons.Default.ConfirmationNumber else Icons.Default.Block,
                            contentDescription = null,
                            tint = if (isShopOpenNow) Amber500 else Slate600
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                !shop.acceptingQueue -> "Queue Paused"
                                !withinWorkingHours -> "Shop Closed"
                                selectedItems.isNotEmpty() && (netTotalPrice > 0.0 || effectiveUseCoins) ->
                                    "Get Queue Token • ${formatCurrency(netTotalPrice)}"
                                else -> "Get Queue Token"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = if (isShopOpenNow) Color.White else Slate600
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerCoinsWalletCard(
    wallet: WalletEntity,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = Slate900),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(3.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Amber500.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .testTag("customer_wallet_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Amber500.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MonetizationOn,
                        contentDescription = "Game Coins Wallet",
                        tint = Amber500,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Game Coins Wallet",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "${COINS_PER_CURRENCY_UNIT} coins = ${formatCurrency(1.0)} discount • Tap for history",
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate400,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${wallet.coinBalance} coins",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = Amber500
                )
                Text(
                    text = "Worth ${formatCurrency(wallet.equivalentCurrencyValue)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Emerald500
                )
            }
        }
    }
}

@Composable
private fun CoinsWalletDialog(
    wallet: WalletEntity,
    transactions: List<WalletTransactionEntity>,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("coins_wallet_dialog")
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.MonetizationOn,
                            contentDescription = null,
                            tint = Amber600,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Shared Coins Wallet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Surface(
                    color = Slate900,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "AVAILABLE BALANCE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Slate400,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${wallet.coinBalance} coins",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Black,
                                    color = Amber500
                                )
                            }
                            Text(
                                text = "Worth ${formatCurrency(wallet.equivalentCurrencyValue)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Emerald500
                            )
                        }
                        HorizontalDivider(color = Slate800)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Earned: ${wallet.lifetimeEarned}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate200
                            )
                            Text(
                                text = "Spent: ${wallet.lifetimeRedeemed}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate200
                            )
                        }
                    }
                }

                Surface(
                    color = Amber50,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Sign in with the same Google account in your connected game apps to earn coins automatically and spend them for discounts at participating shops (${COINS_PER_CURRENCY_UNIT} coins = ${formatCurrency(1.0)}).",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate700,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Text(
                    text = "Recent Coin Activity",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Slate700
                )

                if (transactions.isEmpty()) {
                    Surface(
                        color = Slate50,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No coin transactions yet. Play your connected games or redeem coins at checkout to see activity here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600,
                            modifier = Modifier.padding(14.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(transactions, key = { it.id }) { tx ->
                            val isCredit = tx.transactionType != WalletTransactionType.REDEEM
                            val dateLabel = remember(tx.createdAt) {
                                val dt = tx.createdAt?.toDate() ?: Date()
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault())
                                    .format(dt)
                            }
                            Surface(
                                color = Slate50,
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when (tx.transactionType) {
                                                WalletTransactionType.EARN -> "Earned • ${tx.sourceApp}"
                                                WalletTransactionType.REDEEM -> "Redeemed • ${tx.shopName.ifBlank { tx.sourceApp }}"
                                                WalletTransactionType.REFUND -> "Refunded • ${tx.shopName.ifBlank { tx.sourceApp }}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Slate900
                                        )
                                        Text(
                                            text = buildString {
                                                if (tx.note.isNotBlank()) {
                                                    append(tx.note)
                                                    append(" • ")
                                                }
                                                append(dateLabel)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Slate600,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isCredit) "+${tx.amount}" else "-${tx.amount}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isCredit) Emerald600 else Rose500
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = Slate900, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
