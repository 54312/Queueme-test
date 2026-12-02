package com.example.ui.provider

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.billing.ShopBillingUiState
import com.example.data.model.ALL_WEEKDAYS
import com.example.data.model.COINS_PER_CURRENCY_UNIT
import com.example.data.model.DEFAULT_CLOSE_TIME
import com.example.data.model.DEFAULT_MAX_COIN_DISCOUNT_PERCENT
import com.example.data.model.DEFAULT_OPEN_TIME
import com.example.data.model.DEFAULT_WORKING_DAYS
import com.example.data.model.FeedbackEntity
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.QueueTicketEntity
import com.example.data.model.ServiceEntity
import com.example.data.model.ServiceUnit
import com.example.data.model.ShopEntity
import com.example.data.model.formatQuantityNumber
import com.example.data.model.weekdayDisplayLabel
import com.example.ui.ProviderUiState
import com.example.ui.QueueViewModel
import com.example.ui.theme.*
import com.example.util.ShopCounterBadge
import com.example.util.deviceCurrencySymbol
import com.example.util.formatCurrency
import java.util.Locale

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

enum class ProviderTab {
    QUEUE,
    SERVICES,
    ANALYTICS,
    QR_POSTER,
    FEEDBACK
}

@Composable
fun ProviderScreen(
    viewModel: QueueViewModel,
    billingState: ShopBillingUiState = ShopBillingUiState(),
    onPurchaseExtraShop: (Activity) -> Unit = {},
    onRefreshBillingProduct: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val providerState by viewModel.providerState.collectAsState()
    val ownedShops by viewModel.ownedShops.collectAsState()
    var selectedTab by remember { mutableStateOf(ProviderTab.QUEUE) }
    val context = LocalContext.current

    val shop = providerState.selectedShop

    if (shop == null) {
        if (providerState.isLoadingOwnedShops || (providerState.isCreatingShop && !providerState.isCreateShopDialogOpen)) {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Amber500)
            }
        } else {
            EmptyOwnerShopState(
                onCreateShopClick = { viewModel.setCreateShopDialogOpen(true) },
                onCreateDemoShopClick = { viewModel.createDemoBarbershopForOwner() },
                modifier = modifier.fillMaxSize()
            )
            if (providerState.isCreateShopDialogOpen) {
                CreateShopDialog(
                    isSaving = providerState.isCreatingShop,
                    serverError = providerState.createShopError,
                    onDismiss = {
                        if (!providerState.isCreatingShop) {
                            viewModel.setCreateShopDialogOpen(false)
                        }
                    },
                    onConfirm = { name, category, desc, code, avgWait, days, openTime, closeTime ->
                        viewModel.createNewShop(name, category, desc, code, avgWait, days, openTime, closeTime)
                    }
                )
            }
            if (providerState.isUnlockShopDialogOpen) {
                UnlockShopSlotDialog(
                    usedShops = ownedShops.size,
                    maxShopsAllowed = providerState.maxShopsAllowed,
                    subscriptionActive = providerState.subscriptionActive,
                    hasPausedExtraShops = providerState.extraShopsAboveQuotaCount > 0,
                    billingState = billingState,
                    onDismiss = { viewModel.setUnlockShopDialogOpen(false) },
                    onRetryLoadProduct = onRefreshBillingProduct,
                    onPurchaseClick = {
                        context.findActivity()?.let(onPurchaseExtraShop)
                    }
                )
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Shop Selector, Hours & Status Header
        ProviderShopHeader(
            currentShop = shop,
            allShops = ownedShops,
            maxShopsAllowed = providerState.maxShopsAllowed,
            subscriptionActive = providerState.subscriptionActive,
            isSelectedShopLocked = providerState.isSelectedShopLockedBySubscription,
            extraShopsAboveQuotaCount = providerState.extraShopsAboveQuotaCount,
            isUpdatingStatus = providerState.isSavingShopSettings,
            onSelectShop = { viewModel.selectShopForProvider(it) },
            onCreateShopClick = { viewModel.setCreateShopDialogOpen(true) },
            onUnlockExtraShopClick = { viewModel.setUnlockShopDialogOpen(true) },
            onShowQrCounter = { selectedTab = ProviderTab.QR_POSTER },
            onOpenHoursDialog = { viewModel.setHoursDialogOpen(true) },
            onOpenCoinDiscountDialog = { viewModel.setCoinDiscountDialogOpen(true) },
            onToggleAcceptingQueue = { viewModel.toggleShopAcceptingQueue(it) },
            onRequestDeleteShop = { viewModel.requestDeleteShop(shop) }
        )

        // Navigation Tabs
        ScrollableTabRow(
            selectedTabIndex = selectedTab.ordinal,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            edgePadding = 12.dp
        ) {
            Tab(
                selected = selectedTab == ProviderTab.QUEUE,
                onClick = { selectedTab = ProviderTab.QUEUE },
                text = { Text("Queue (${providerState.waitingTickets.size})", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.FormatListNumbered, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tab_queue")
            )
            Tab(
                selected = selectedTab == ProviderTab.SERVICES,
                onClick = { selectedTab = ProviderTab.SERVICES },
                text = { Text("Services", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Outlined.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tab_services")
            )
            Tab(
                selected = selectedTab == ProviderTab.ANALYTICS,
                onClick = { selectedTab = ProviderTab.ANALYTICS },
                text = { Text("Analytics", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.BarChart, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tab_analytics")
            )
            Tab(
                selected = selectedTab == ProviderTab.QR_POSTER,
                onClick = { selectedTab = ProviderTab.QR_POSTER },
                text = { Text("QR Code", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tab_qr")
            )
            Tab(
                selected = selectedTab == ProviderTab.FEEDBACK,
                onClick = { selectedTab = ProviderTab.FEEDBACK },
                text = { Text("Reviews", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tab_feedback")
            )
        }

        // Tab Content
        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                ProviderTab.QUEUE -> {
                    ProviderQueueTabView(
                        providerState = providerState,
                        onCallNext = { viewModel.callNextCustomer() },
                        onMarkDone = { viewModel.markCurrentServingDone() },
                        onNoShow = { viewModel.markNoShow(it) },
                        onDelay = { viewModel.delayTicket(it) },
                        onEditPayment = { viewModel.requestEditTicketPayment(it) }
                    )
                }
                ProviderTab.SERVICES -> {
                    ProviderServicesTabView(
                        services = providerState.services,
                        deletingServiceId = providerState.deletingServiceId,
                        onAddServiceClick = { viewModel.setAddServiceDialogOpen(true) },
                        onDeleteServiceClick = { viewModel.requestDeleteService(it) }
                    )
                }
                ProviderTab.ANALYTICS -> {
                    ProviderAnalyticsTabView(
                        analytics = providerState.dailyAnalytics,
                        avgRating = providerState.averageRating,
                        feedbackCount = providerState.feedbacks.size
                    )
                }
                ProviderTab.QR_POSTER -> {
                    ProviderQrPosterTabView(shop = shop)
                }
                ProviderTab.FEEDBACK -> {
                    ProviderFeedbackTabView(
                        feedbacks = providerState.feedbacks,
                        avgRating = providerState.averageRating,
                        completedCount = providerState.completedCountToday
                    )
                }
            }
        }
    }

    // Dialogs
    if (providerState.isAddServiceDialogOpen) {
        AddServiceDialog(
            isSaving = providerState.isSavingService,
            serverError = providerState.serviceDialogError,
            onDismiss = {
                if (!providerState.isSavingService) {
                    viewModel.setAddServiceDialogOpen(false)
                }
            },
            onConfirm = { name, duration, price, desc, unit ->
                viewModel.addNewService(name, duration, price, desc, unit)
            }
        )
    }

    val serviceToDelete = providerState.servicePendingDelete
    if (serviceToDelete != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissDeleteService() },
            title = { Text("Delete Service?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Remove \"${serviceToDelete.name}\" from ${shop.name}'s booking menu?")
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmDeleteService() },
                    colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White),
                    modifier = Modifier.testTag("confirm_delete_service_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { viewModel.dismissDeleteService() }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (providerState.isCreateShopDialogOpen) {
        CreateShopDialog(
            isSaving = providerState.isCreatingShop,
            serverError = providerState.createShopError,
            onDismiss = {
                if (!providerState.isCreatingShop) {
                    viewModel.setCreateShopDialogOpen(false)
                }
            },
            onConfirm = { name, category, desc, code, avgWait, days, openTime, closeTime ->
                viewModel.createNewShop(name, category, desc, code, avgWait, days, openTime, closeTime)
            }
        )
    }

    if (providerState.isHoursDialogOpen) {
        ShopHoursDialog(
            shop = shop,
            isSaving = providerState.isSavingShopSettings,
            serverError = providerState.hoursDialogError,
            onDismiss = {
                if (!providerState.isSavingShopSettings) {
                    viewModel.setHoursDialogOpen(false)
                }
            },
            onSave = { days, openTime, closeTime, acceptingQueue ->
                viewModel.saveShopScheduleAndStatus(days, openTime, closeTime, acceptingQueue)
            }
        )
    }

    if (providerState.isCoinDiscountDialogOpen) {
        CoinDiscountSettingsDialog(
            shop = shop,
            isSaving = providerState.isSavingShopSettings,
            serverError = providerState.coinDiscountDialogError,
            onDismiss = {
                if (!providerState.isSavingShopSettings) {
                    viewModel.setCoinDiscountDialogOpen(false)
                }
            },
            onSave = { acceptsCoins, maxPercent ->
                viewModel.saveShopCoinDiscountSettings(acceptsCoins, maxPercent)
            }
        )
    }

    val shopToDelete = providerState.shopPendingDelete
    if (shopToDelete != null) {
        DeleteShopConfirmDialog(
            shop = shopToDelete,
            isDeleting = providerState.isDeletingShop,
            onDismiss = { viewModel.dismissDeleteShop() },
            onConfirmDelete = { viewModel.confirmDeleteShop() }
        )
    }

    val ticketForPayment = providerState.ticketPendingPaymentEdit
    if (ticketForPayment != null) {
        TicketPaymentDialog(
            ticket = ticketForPayment,
            isSaving = providerState.isSavingPayment,
            onDismiss = { viewModel.dismissEditTicketPayment() },
            onSelectPayment = { status, method ->
                viewModel.updateTicketPayment(ticketForPayment, status, method)
            }
        )
    }

    val unpaidServingTicket = providerState.ticketPendingUnpaidCompletion
    if (unpaidServingTicket != null) {
        CompleteUnpaidTicketDialog(
            ticket = unpaidServingTicket,
            onDismiss = { viewModel.dismissUnpaidCompletionDialog() },
            onCompleteWithMethod = { method ->
                viewModel.completeServingWithPayment(method)
            }
        )
    }

    if (providerState.isUnlockShopDialogOpen) {
        UnlockShopSlotDialog(
            usedShops = ownedShops.size,
            maxShopsAllowed = providerState.maxShopsAllowed,
            subscriptionActive = providerState.subscriptionActive,
            hasPausedExtraShops = providerState.extraShopsAboveQuotaCount > 0,
            billingState = billingState,
            onDismiss = { viewModel.setUnlockShopDialogOpen(false) },
            onRetryLoadProduct = onRefreshBillingProduct,
            onPurchaseClick = {
                context.findActivity()?.let(onPurchaseExtraShop)
            }
        )
    }
}

@Composable
fun ProviderShopHeader(
    currentShop: ShopEntity,
    allShops: List<ShopEntity>,
    maxShopsAllowed: Int,
    subscriptionActive: Boolean,
    isSelectedShopLocked: Boolean,
    extraShopsAboveQuotaCount: Int,
    isUpdatingStatus: Boolean,
    onSelectShop: (ShopEntity) -> Unit,
    onCreateShopClick: () -> Unit,
    onUnlockExtraShopClick: () -> Unit,
    onShowQrCounter: () -> Unit,
    onOpenHoursDialog: () -> Unit,
    onOpenCoinDiscountDialog: () -> Unit,
    onToggleAcceptingQueue: (Boolean) -> Unit,
    onRequestDeleteShop: () -> Unit,
    modifier: Modifier = Modifier
) {
    var shopSwitcherExpanded by remember { mutableStateOf(false) }
    var actionsMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { shopSwitcherExpanded = true }
                    ) {
                        Text(
                            text = currentShop.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Switch Shop",
                            tint = Slate600
                        )
                    }

                    DropdownMenu(
                        expanded = shopSwitcherExpanded,
                        onDismissRequest = { shopSwitcherExpanded = false }
                    ) {
                        allShops.forEach { s ->
                            DropdownMenuItem(
                                text = { Text("${s.name} (Code: ${s.shortCode})") },
                                onClick = {
                                    shopSwitcherExpanded = false
                                    onSelectShop(s)
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                val canCreateFree = allShops.size < maxShopsAllowed
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (canCreateFree) Icons.Default.Add else Icons.Default.WorkspacePremium,
                                        contentDescription = null,
                                        tint = Amber600,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            canCreateFree -> "Create New Shop (${allShops.size}/$maxShopsAllowed)"
                                            subscriptionActive -> "2-Shop Plan Full (${allShops.size}/$maxShopsAllowed)"
                                            else -> "Subscribe for 2nd Shop (${allShops.size}/$maxShopsAllowed)"
                                        },
                                        color = Amber600,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            },
                            onClick = {
                                shopSwitcherExpanded = false
                                onCreateShopClick()
                            }
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Code: ",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate600
                        )
                        Text(
                            text = currentShop.shortCode,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Amber700,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = " • ${currentShop.category}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate400,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        onClick = onShowQrCounter,
                        modifier = Modifier.testTag("show_counter_badge_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Badge", fontSize = 12.sp)
                    }

                    Box {
                        IconButton(
                            onClick = { actionsMenuExpanded = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("shop_options_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Shop Settings & Actions",
                                tint = Slate700
                            )
                        }

                        DropdownMenu(
                            expanded = actionsMenuExpanded,
                            onDismissRequest = { actionsMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Working Hours & Status") },
                                leadingIcon = {
                                    Icon(Icons.Default.Schedule, contentDescription = null, tint = Amber600)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onOpenHoursDialog()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (currentShop.acceptsCoinDiscount) {
                                            "Coin Discounts (Up to ${currentShop.effectiveMaxCoinDiscountPercent}%)"
                                        } else {
                                            "Coin Discounts (Off)"
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.MonetizationOn,
                                        contentDescription = null,
                                        tint = if (currentShop.acceptsCoinDiscount) Emerald600 else Amber600
                                    )
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onOpenCoinDiscountDialog()
                                },
                                modifier = Modifier.testTag("menu_coin_discounts_item")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (currentShop.acceptingQueue) "Pause Queue" else "Open Queue")
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (currentShop.acceptingQueue) Icons.Default.PauseCircleOutline else Icons.Default.PlayCircleOutline,
                                        contentDescription = null,
                                        tint = if (currentShop.acceptingQueue) Slate700 else Emerald600
                                    )
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onToggleAcceptingQueue(!currentShop.acceptingQueue)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Create New Shop (${allShops.size}/$maxShopsAllowed)") },
                                leadingIcon = {
                                    Icon(Icons.Default.AddBusiness, contentDescription = null, tint = Slate700)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onCreateShopClick()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (subscriptionActive) {
                                            "2-Shop Pro Plan (Active)"
                                        } else {
                                            "Subscribe for 2nd Shop"
                                        },
                                        color = if (subscriptionActive) Emerald600 else Amber700,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.WorkspacePremium,
                                        contentDescription = null,
                                        tint = if (subscriptionActive) Emerald600 else Amber600
                                    )
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onUnlockExtraShopClick()
                                },
                                modifier = Modifier.testTag("menu_buy_shop_slot_item")
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text("Delete Shop", color = Rose500, fontWeight = FontWeight.Bold)
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Rose500)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onRequestDeleteShop()
                                },
                                modifier = Modifier.testTag("menu_delete_shop_item")
                            )
                        }
                    }
                }
            }

            // Working Hours & Open/Paused Status Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = { if (!isUpdatingStatus) onToggleAcceptingQueue(!currentShop.acceptingQueue) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (currentShop.acceptingQueue) Emerald100 else Color(0xFFFEE2E2),
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("shop_status_toggle_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isUpdatingStatus) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = if (currentShop.acceptingQueue) Emerald600 else Rose500
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (currentShop.acceptingQueue) Emerald600 else Rose500)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (currentShop.acceptingQueue) "Open" else "Paused",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (currentShop.acceptingQueue) Emerald600 else Rose500
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (currentShop.acceptingQueue) {
                                Icons.Default.PauseCircleOutline
                            } else {
                                Icons.Default.PlayCircleOutline
                            },
                            contentDescription = if (currentShop.acceptingQueue) "Pause Shop" else "Resume Shop",
                            tint = if (currentShop.acceptingQueue) Emerald600 else Rose500,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Surface(
                    onClick = onOpenHoursDialog,
                    shape = RoundedCornerShape(10.dp),
                    color = Slate100,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("edit_shop_hours_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = "Working Hours",
                                tint = Slate600,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = currentShop.formattedWorkingHours,
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate700,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Hours",
                            tint = Amber700,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Coin Discount Status Shortcut
            Surface(
                onClick = onOpenCoinDiscountDialog,
                shape = RoundedCornerShape(10.dp),
                color = if (currentShop.acceptsCoinDiscount) Emerald100 else Slate100,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shop_coin_discount_chip")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MonetizationOn,
                            contentDescription = "Coin Discounts",
                            tint = if (currentShop.acceptsCoinDiscount) Emerald600 else Amber700,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (currentShop.acceptsCoinDiscount) {
                                "Game Coins Accepted • Up to ${currentShop.effectiveMaxCoinDiscountPercent}% off (${COINS_PER_CURRENCY_UNIT} coins = ${formatCurrency(1.0)})"
                            } else {
                                "Game Coin Discounts Off • Tap to accept coins"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (currentShop.acceptsCoinDiscount) Emerald600 else Slate700,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Configure Coin Discounts",
                        tint = if (currentShop.acceptsCoinDiscount) Emerald600 else Slate600,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (isSelectedShopLocked || extraShopsAboveQuotaCount > 0) {
                Surface(
                    color = if (isSelectedShopLocked) Color(0xFFFEE2E2) else Amber100,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("subscription_paused_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PauseCircleOutline,
                                contentDescription = null,
                                tint = if (isSelectedShopLocked) Rose500 else Amber700,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSelectedShopLocked) {
                                    "Paused — 2-Shop Pro subscription required to reopen this extra shop."
                                } else {
                                    "$extraShopsAboveQuotaCount extra shop paused until you resubscribe."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelectedShopLocked) Rose500 else Amber700,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = onUnlockExtraShopClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .testTag("resubscribe_paused_shop_button")
                        ) {
                            Text(
                                text = "Resubscribe",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSelectedShopLocked) Rose500 else Amber700
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProviderQueueTabView(
    providerState: ProviderUiState,
    onCallNext: () -> Unit,
    onMarkDone: () -> Unit,
    onNoShow: (QueueTicketEntity) -> Unit,
    onDelay: (QueueTicketEntity) -> Unit,
    onEditPayment: (QueueTicketEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val serving = providerState.servingTicket
    val waiting = providerState.waitingTickets

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // NOW SERVING HERO CARD
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Slate900),
                shape = RoundedCornerShape(24.dp),
                elevation = CardDefaults.cardElevation(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(2.dp, if (serving != null) Emerald500 else Slate700, RoundedCornerShape(24.dp))
                    .testTag("now_serving_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (serving != null) Emerald500 else Amber500)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "NOW SERVING",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (serving != null) Emerald500 else Amber500,
                                letterSpacing = 1.2.sp
                            )
                        }

                        if (serving != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Emerald100)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "In Progress",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Emerald600,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (serving != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = serving.formattedToken,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Black,
                                color = Emerald500
                            )
                            Text(
                                text = serving.customerName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = buildString {
                                    append(serving.serviceName)
                                    if (serving.totalQuantity > 0.0 && (serving.totalQuantity > 1.0 || serving.totalQuantity % 1.0 != 0.0)) {
                                        val formattedQty = formatQuantityNumber(serving.totalQuantity)
                                        if (serving.totalQuantity % 1.0 == 0.0) {
                                            append(" ($formattedQty items)")
                                        } else {
                                            append(" (Qty: $formattedQty)")
                                        }
                                    }
                                    if (serving.totalPrice > 0.0) {
                                        append(" • ${formatCurrency(serving.totalPrice)}")
                                    }
                                    append(" • ${serving.customerPhone.ifBlank { "Walk-in" }}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate400
                            )
                            if (serving.discountAmount > 0.0 && serving.coinsRedeemed > 0L) {
                                Text(
                                    text = "Coins Discount: -${formatCurrency(serving.discountAmount)} (${serving.coinsRedeemed} coins redeemed)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Emerald500
                                )
                            }
                            if (serving.customerNote.isNotBlank()) {
                                Surface(
                                    color = Slate800,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .testTag("serving_customer_note")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChatBubbleOutline,
                                            contentDescription = "Customer note",
                                            tint = Amber500,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Note: ${serving.customerNote}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Slate200
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            TicketPaymentChip(
                                ticket = serving,
                                onClick = { onEditPayment(serving) }
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onMarkDone,
                                colors = ButtonDefaults.buttonColors(containerColor = Emerald600),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("mark_done_button")
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mark Done (TTS)", fontWeight = FontWeight.Bold)
                            }

                            FilledTonalButton(
                                onClick = onCallNext,
                                enabled = waiting.isNotEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("call_next_customer_button")
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Call Next")
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Ready for Next Customer",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (waiting.isNotEmpty()) "${waiting.size} customers waiting in line" else "Queue is currently empty",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate400
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Button(
                                onClick = onCallNext,
                                enabled = waiting.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = Amber600),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("call_first_customer_button")
                            ) {
                                Icon(Icons.Default.Campaign, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Call Next Customer", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }

        // WAITING QUEUE SECTION
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Waiting Queue (${waiting.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${providerState.completedCountToday} served today",
                    style = MaterialTheme.typography.labelSmall,
                    color = Emerald600,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (waiting.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.HourglassEmpty,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Waiting Customers",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate700
                        )
                        Text(
                            text = "Customers can scan your shop QR code or enter code to join.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate400,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        items(waiting, key = { it.id }) { ticket ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Slate200, RoundedCornerShape(16.dp))
                    .testTag("waiting_ticket_${ticket.formattedToken}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Amber100),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ticket.formattedToken,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = Amber700,
                            fontSize = 13.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ticket.customerName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = buildString {
                                append(ticket.serviceName)
                                if (ticket.totalPrice > 0.0) {
                                    append(" • ${formatCurrency(ticket.totalPrice)}")
                                }
                                append(" • ~${ticket.estimatedWaitMinutes}m wait")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                        if (ticket.discountAmount > 0.0 && ticket.coinsRedeemed > 0L) {
                            Text(
                                text = "Coins Discount: -${formatCurrency(ticket.discountAmount)} (${ticket.coinsRedeemed} coins)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Emerald600
                            )
                        }
                        if (ticket.customerNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                color = Amber50,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("waiting_customer_note_${ticket.formattedToken}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = "Customer note",
                                        tint = Amber700,
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = ticket.customerNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Amber700
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        TicketPaymentChip(
                            ticket = ticket,
                            onClick = { onEditPayment(ticket) }
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onDelay(ticket) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Update, contentDescription = "+5 Min", tint = Slate600, modifier = Modifier.size(18.dp))
                        }

                        IconButton(
                            onClick = { onNoShow(ticket) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Rose500, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProviderServicesTabView(
    services: List<ServiceEntity>,
    deletingServiceId: String?,
    onAddServiceClick: () -> Unit,
    onDeleteServiceClick: (ServiceEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Menu Services & Pricing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Button(
                    onClick = onAddServiceClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Slate900,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("add_service_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Amber500, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Service", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (services.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MenuBook,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No Services Added Yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Slate700
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap Add Service to list appointments and pricing for your customers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        items(services, key = { it.id }) { svc ->
            val isDeletingThis = deletingServiceId == svc.id
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("service_card_${svc.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = svc.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${svc.durationMinutes} mins • ${svc.formatPriceWithUnit(formatCurrency(svc.price))}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Amber700,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (svc.description.isNotBlank()) {
                            Text(
                                text = svc.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate600
                            )
                        }
                    }

                    if (isDeletingThis) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(12.dp)
                                .size(20.dp),
                            color = Rose500,
                            strokeWidth = 2.dp
                        )
                    } else {
                        IconButton(
                            onClick = { onDeleteServiceClick(svc) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("delete_service_button_${svc.id}")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Service", tint = Rose500)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProviderQrPosterTabView(
    shop: ShopEntity,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Shop Counter QR Code Poster",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Show this on your front desk or print for customers to scan and join instantly.",
                style = MaterialTheme.typography.bodySmall,
                color = Slate600,
                textAlign = TextAlign.Center
            )
        }

        item {
            ShopCounterBadge(
                shopName = shop.name,
                shortCode = shop.shortCode,
                shopId = shop.id,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun ProviderFeedbackTabView(
    feedbacks: List<FeedbackEntity>,
    avgRating: Double,
    completedCount: Int,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Slate900),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "RATING",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate400,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "%.1f".format(avgRating),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = Amber500
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Filled.Star, contentDescription = null, tint = Amber500, modifier = Modifier.size(24.dp))
                        }
                    }

                    Box(modifier = Modifier.width(1.dp).height(40.dp).background(Slate700))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "TOTAL SERVED",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate400,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$completedCount",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = Emerald500
                        )
                    }

                    Box(modifier = Modifier.width(1.dp).height(40.dp).background(Slate700))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "REVIEWS",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate400,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${feedbacks.size}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Customer Feedback & Ratings",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (feedbacks.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No reviews yet. Completed customers will be prompted to leave feedback.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate600,
                        modifier = Modifier.padding(20.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        items(feedbacks, key = { it.id }) { fb ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
                modifier = Modifier.fillMaxWidth()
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
                        Text(
                            text = fb.customerName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Row {
                            for (i in 1..fb.rating) {
                                Icon(Icons.Filled.Star, contentDescription = null, tint = Amber500, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (fb.comment.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "\"${fb.comment}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate700
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddServiceDialog(
    isSaving: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, duration: Int, price: Double, description: String, unit: ServiceUnit) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("15") }
    var price by remember { mutableStateOf("20.00") }
    var description by remember { mutableStateOf("") }
    var selectedUnit by remember { mutableStateOf(ServiceUnit.ITEM) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val activeError = validationError ?: serverError
    val priceUnitSuffix = if (selectedUnit.isMeasurable) " / ${selectedUnit.shortLabel}" else ""

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("add_service_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Add New Service or Item",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                if (activeError != null) {
                    Surface(
                        color = Rose500.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_service_error_banner")
                    ) {
                        Text(
                            text = activeError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose500,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        validationError = null
                    },
                    label = { Text("Item / Service Name *") },
                    placeholder = { Text("e.g. Haircut, Basmati Rice, or Milk") },
                    singleLine = true,
                    enabled = !isSaving,
                    isError = validationError != null && name.isBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_name_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Unit of Measurement",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Slate700
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ServiceUnit.entries.forEach { unit ->
                            FilterChip(
                                selected = selectedUnit == unit,
                                onClick = { if (!isSaving) selectedUnit = unit },
                                label = {
                                    Text(
                                        text = unit.displayLabel,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                enabled = !isSaving,
                                modifier = Modifier.testTag("unit_chip_${unit.name.lowercase(Locale.US)}")
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = duration,
                        onValueChange = {
                            duration = it
                            validationError = null
                        },
                        label = { Text("Duration (mins)") },
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("service_duration_input")
                    )

                    OutlinedTextField(
                        value = price,
                        onValueChange = {
                            price = it
                            validationError = null
                        },
                        label = { Text("Price (${deviceCurrencySymbol()}$priceUnitSuffix)") },
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("service_price_input")
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            val cleanName = name.trim()
                            val parsedDur = duration.trim().toIntOrNull()
                            val currencySym = deviceCurrencySymbol()
                            val normalizedPriceStr = price.trim()
                                .replace(currencySym, "")
                                .replace("$", "")
                                .replace(",", ".")
                                .trim()
                            val parsedPrice = if (normalizedPriceStr.isBlank()) 0.0 else normalizedPriceStr.toDoubleOrNull()

                            when {
                                cleanName.isBlank() -> {
                                    validationError = "Please enter a service name."
                                }
                                parsedDur == null || parsedDur !in 1..480 -> {
                                    validationError = "Duration must be between 1 and 480 minutes."
                                }
                                parsedPrice == null || parsedPrice < 0.0 || parsedPrice > 100000.0 -> {
                                    validationError = "Enter a valid non-negative price."
                                }
                                else -> {
                                    validationError = null
                                    onConfirm(cleanName, parsedDur, parsedPrice, description.trim(), selectedUnit)
                                }
                            }
                        },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_service_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreateShopDialog(
    isSaving: Boolean = false,
    serverError: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        category: String,
        description: String,
        code: String,
        avgWait: Int,
        workingDays: List<String>,
        openTime: String,
        closeTime: String
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Retail & Services") }
    var description by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var avgWait by remember { mutableStateOf("12") }
    var workingDays by remember { mutableStateOf(DEFAULT_WORKING_DAYS) }
    var openTime by remember { mutableStateOf(DEFAULT_OPEN_TIME) }
    var closeTime by remember { mutableStateOf(DEFAULT_CLOSE_TIME) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var codeError by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = { if (!isSaving) onDismiss() }) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("create_shop_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Register Your Shop",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        nameError = null
                    },
                    label = { Text("Shop / Business Name *") },
                    singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { err -> { Text(err, color = Rose500) } },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_shop_name_input")
                )

                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category (e.g. Salon, Clinic, Cafe)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { input ->
                            val digitsOnly = input.filter(Char::isDigit)
                            if (digitsOnly.length <= 6) {
                                code = digitsOnly
                                codeError = null
                            }
                        },
                        label = { Text("Code (4-6 digits)") },
                        placeholder = { Text("Auto") },
                        singleLine = true,
                        isError = codeError != null,
                        supportingText = {
                            Text(
                                text = codeError ?: "Optional; auto-assigns 4–6 digits",
                                color = if (codeError != null) Rose500 else Slate600
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.2f)
                    )

                    OutlinedTextField(
                        value = avgWait,
                        onValueChange = { input -> avgWait = input.filter(Char::isDigit).take(3) },
                        label = { Text("Avg Wait (m)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.8f)
                    )
                }

                WorkingHoursEditorSection(
                    selectedDays = workingDays,
                    openTime = openTime,
                    closeTime = closeTime,
                    onToggleDay = { day ->
                        workingDays = if (day in workingDays) {
                            workingDays.filterNot { it == day }
                        } else {
                            ALL_WEEKDAYS.filter { it == day || it in workingDays }
                        }
                    },
                    onOpenTimeSelected = { openTime = it },
                    onCloseTimeSelected = { closeTime = it }
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!serverError.isNullOrBlank()) {
                    Text(
                        text = serverError,
                        style = MaterialTheme.typography.bodySmall,
                        color = Rose500
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            when {
                                name.isBlank() -> nameError = "Enter a shop name."
                                code.isNotEmpty() && code.length !in 4..6 -> {
                                    codeError = "Use 4–6 digits or leave blank."
                                }
                                else -> {
                                    val wait = (avgWait.toIntOrNull() ?: 12).coerceIn(1, 240)
                                    onConfirm(name, category, description, code, wait, workingDays, openTime, closeTime)
                                }
                            }
                        },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_shop_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text("Create Shop", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShopHoursDialog(
    shop: ShopEntity,
    isSaving: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onSave: (workingDays: List<String>, openTime: String, closeTime: String, acceptingQueue: Boolean) -> Unit
) {
    var workingDays by remember(shop.id, shop.workingDays) {
        mutableStateOf(
            if (shop.workingDays.isEmpty()) DEFAULT_WORKING_DAYS else shop.workingDays
        )
    }
    var openTime by remember(shop.id, shop.openTime) {
        mutableStateOf(shop.openTime.ifBlank { DEFAULT_OPEN_TIME })
    }
    var closeTime by remember(shop.id, shop.closeTime) {
        mutableStateOf(shop.closeTime.ifBlank { DEFAULT_CLOSE_TIME })
    }
    var acceptingQueue by remember(shop.id, shop.acceptingQueue) {
        mutableStateOf(shop.acceptingQueue)
    }
    var localError by remember { mutableStateOf<String?>(null) }

    val activeError = localError ?: serverError

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("shop_hours_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Working Hours & Status",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                if (activeError != null) {
                    Surface(
                        color = Rose500.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = activeError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose500,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Manual Open / Paused Toggle
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Slate100,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (acceptingQueue) "Accepting Queue (Open)" else "Queue Paused",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (acceptingQueue) Emerald600 else Rose500
                            )
                            Text(
                                text = if (acceptingQueue) {
                                    "Visible to customers for live check-in"
                                } else {
                                    "Customers cannot join while paused"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate600
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = acceptingQueue,
                            enabled = !isSaving,
                            onCheckedChange = { acceptingQueue = it },
                            modifier = Modifier.testTag("accepting_queue_switch")
                        )
                    }
                }

                WorkingHoursEditorSection(
                    selectedDays = workingDays,
                    openTime = openTime,
                    closeTime = closeTime,
                    enabled = !isSaving,
                    onToggleDay = { day ->
                        localError = null
                        workingDays = if (day in workingDays) {
                            workingDays.filterNot { it == day }
                        } else {
                            ALL_WEEKDAYS.filter { it == day || it in workingDays }
                        }
                    },
                    onOpenTimeSelected = { openTime = it },
                    onCloseTimeSelected = { closeTime = it }
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            if (workingDays.isEmpty()) {
                                localError = "Select at least one working day."
                            } else {
                                localError = null
                                onSave(workingDays, openTime, closeTime, acceptingQueue)
                            }
                        },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_shop_hours_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoinDiscountSettingsDialog(
    shop: ShopEntity,
    isSaving: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onSave: (acceptsCoinDiscount: Boolean, maxCoinDiscountPercent: Int) -> Unit
) {
    var acceptsCoins by remember(shop.id, shop.acceptsCoinDiscount) {
        mutableStateOf(shop.acceptsCoinDiscount)
    }
    var maxPercent by remember(shop.id, shop.maxCoinDiscountPercent) {
        mutableStateOf(
            if (shop.maxCoinDiscountPercent in 5..50) shop.maxCoinDiscountPercent else DEFAULT_MAX_COIN_DISCOUNT_PERCENT
        )
    }
    val presetCaps = listOf(10, 15, 20, 30, 50)
    val exampleOrder = 20.0
    val exampleSavings = exampleOrder * (maxPercent / 100.0)
    val exampleCoins = (exampleSavings * COINS_PER_CURRENCY_UNIT).toInt()

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("coin_discount_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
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
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (acceptsCoins) Emerald100 else Amber100),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MonetizationOn,
                                contentDescription = null,
                                tint = if (acceptsCoins) Emerald600 else Amber700
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Coin Discount Settings",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${COINS_PER_CURRENCY_UNIT} coins = ${formatCurrency(1.0)} discount",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate600
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (serverError != null) {
                    Surface(
                        color = Rose500.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = serverError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose500,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Slate100,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Accept Game Coins for Discounts",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (acceptsCoins) Emerald600 else Slate800
                            )
                            Text(
                                text = if (acceptsCoins) {
                                    "Customers can redeem earned coins during check-in"
                                } else {
                                    "Disabled — full order price applies at checkout"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate600
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = acceptsCoins,
                            enabled = !isSaving,
                            onCheckedChange = { acceptsCoins = it },
                            modifier = Modifier.testTag("accepts_coin_discount_switch")
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Maximum Discount per Order",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate700
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        presetCaps.forEach { pct ->
                            FilterChip(
                                selected = maxPercent == pct,
                                enabled = !isSaving && acceptsCoins,
                                onClick = { maxPercent = pct },
                                label = {
                                    Text(
                                        text = "Up to $pct%",
                                        fontWeight = if (maxPercent == pct) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.testTag("discount_cap_chip_$pct")
                            )
                        }
                    }

                    Surface(
                        color = if (acceptsCoins) Emerald100.copy(alpha = 0.45f) else Slate50,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (acceptsCoins) {
                                "Example: On a ${formatCurrency(exampleOrder)} order, a customer can redeem up to $exampleCoins coins for ${formatCurrency(exampleSavings)} off ($maxPercent% cap)."
                            } else {
                                "Turn on coin acceptance above to let players redeem points from connected games at your counter."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate700,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = { onSave(acceptsCoins, maxPercent) },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_coin_discount_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WorkingHoursEditorSection(
    selectedDays: List<String>,
    openTime: String,
    closeTime: String,
    enabled: Boolean = true,
    onToggleDay: (String) -> Unit,
    onOpenTimeSelected: (String) -> Unit,
    onCloseTimeSelected: (String) -> Unit
) {
    var pickingOpenTime by remember { mutableStateOf(false) }
    var pickingCloseTime by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Working Days",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Slate700
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ALL_WEEKDAYS.forEach { dayCode ->
                val selected = dayCode in selectedDays
                FilterChip(
                    selected = selected,
                    enabled = enabled,
                    onClick = { onToggleDay(dayCode) },
                    label = {
                        Text(
                            text = weekdayDisplayLabel(dayCode),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    modifier = Modifier.testTag("weekday_chip_$dayCode")
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TimeSelectBox(
                label = "Opens",
                value = openTime,
                enabled = enabled,
                onClick = { pickingOpenTime = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_time_picker_button")
            )
            TimeSelectBox(
                label = "Closes",
                value = closeTime,
                enabled = enabled,
                onClick = { pickingCloseTime = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("close_time_picker_button")
            )
        }
    }

    if (pickingOpenTime) {
        val (h, m) = parseFormattedTimeToHourMinute(openTime, defaultHour = 9, defaultMinute = 0)
        ComposeTimePickerDialog(
            title = "Select Opening Time",
            initialHour = h,
            initialMinute = m,
            onDismiss = { pickingOpenTime = false },
            onConfirm = { newH, newM ->
                pickingOpenTime = false
                onOpenTimeSelected(formatHourMinuteToDisplay(newH, newM))
            }
        )
    }

    if (pickingCloseTime) {
        val (h, m) = parseFormattedTimeToHourMinute(closeTime, defaultHour = 20, defaultMinute = 0)
        ComposeTimePickerDialog(
            title = "Select Closing Time",
            initialHour = h,
            initialMinute = m,
            onDismiss = { pickingCloseTime = false },
            onConfirm = { newH, newM ->
                pickingCloseTime = false
                onCloseTimeSelected(formatHourMinuteToDisplay(newH, newM))
            }
        )
    }
}

@Composable
private fun TimeSelectBox(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { if (enabled) onClick() },
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Slate200),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.heightIn(min = 54.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate600
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Icon(
                imageVector = Icons.Default.AccessTime,
                contentDescription = label,
                tint = Amber600,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposeTimePickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit
) {
    val pickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = false
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pickerState.hour, pickerState.minute) },
                colors = ButtonDefaults.buttonColors(containerColor = Slate900, contentColor = Color.White)
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun DeleteShopConfirmDialog(
    shop: ShopEntity,
    isDeleting: Boolean,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = Rose500
            )
        },
        title = {
            Text(
                text = "Delete \"${shop.name}\"?",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                "This permanently deletes ${shop.name}, its service menu, queue tickets, and customer reviews across all devices. This cannot be undone."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                enabled = !isDeleting,
                colors = ButtonDefaults.buttonColors(containerColor = Rose500, contentColor = Color.White),
                modifier = Modifier.testTag("confirm_delete_shop_button")
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Delete Shop", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !isDeleting) {
                Text("Keep Shop")
            }
        }
    )
}

private fun parseFormattedTimeToHourMinute(
    formatted: String,
    defaultHour: Int,
    defaultMinute: Int
): Pair<Int, Int> {
    val regex = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""", RegexOption.IGNORE_CASE)
    val match = regex.matchEntire(formatted.trim()) ?: return defaultHour to defaultMinute
    val rawHour = match.groupValues[1].toIntOrNull() ?: return defaultHour to defaultMinute
    val minute = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return defaultHour to defaultMinute
    val period = match.groupValues[3].uppercase(Locale.US)
    val hour24 = when {
        period == "AM" && rawHour == 12 -> 0
        period == "PM" && rawHour in 1..11 -> rawHour + 12
        else -> rawHour.coerceIn(0, 23)
    }
    return hour24 to minute
}

private fun formatHourMinuteToDisplay(hour24: Int, minute: Int): String {
    val period = if (hour24 >= 12) "PM" else "AM"
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    return String.format(Locale.US, "%02d:%02d %s", hour12, minute, period)
}

@Composable
private fun EmptyOwnerShopState(
    onCreateShopClick: () -> Unit,
    onCreateDemoShopClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Emerald100),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                tint = Emerald600,
                modifier = Modifier.size(38.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "Launch Your Cloud Queue",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Create your shop to generate a counter QR code and unique 4–6 digit join code that syncs in real time to every customer's phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = Slate600,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onCreateShopClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = Slate900,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("empty_create_shop_button")
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = Amber500)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Create Your Shop", fontWeight = FontWeight.Bold, color = Color.White)
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = onCreateDemoShopClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("create_demo_shop_button")
        ) {
            Text("Quick-Start with Demo Barbershop")
        }
    }
}
