package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.*
import com.example.data.repository.QueueRepository
import com.example.data.repository.ShopCodeAlreadyTakenException
import com.example.data.repository.ShopLimitReachedException
import com.example.util.GoogleQrScanner
import com.example.util.ShopCodeAllocator
import com.example.util.SpeechManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class UserMode {
    CUSTOMER,
    SHOP_OWNER
}

data class QueueNotification(
    val id: String = System.currentTimeMillis().toString(),
    val title: String,
    val message: String,
    val ticketNumber: String,
    val isDoneAnnouncement: Boolean = false
)

data class TurnAlertEvent(
    val ticketId: String,
    val shopName: String,
    val formattedToken: String,
    val milestone: TurnMilestone,
    val peopleAhead: Int
)

data class CustomerUiState(
    val activeTicket: QueueTicketEntity? = null,
    val peopleAhead: Int = 0,
    val enteredCode: String = "",
    val lookupShop: ShopEntity? = null,
    val lookupServices: List<ServiceEntity> = emptyList(),
    val isSearchingCode: Boolean = false,
    val searchError: String? = null,
    val showRatingDialog: Boolean = false,
    val completedTicketForFeedback: QueueTicketEntity? = null,
    val ticketHistory: List<TicketHistoryEntity> = emptyList(),
    val isSyncingHistory: Boolean = false,
    val wallet: WalletEntity = WalletEntity(),
    val walletTransactions: List<WalletTransactionEntity> = emptyList()
)

data class ProviderUiState(
    val selectedShop: ShopEntity? = null,
    val isLoadingOwnedShops: Boolean = true,
    val isCreatingShop: Boolean = false,
    val services: List<ServiceEntity> = emptyList(),
    val servingTicket: QueueTicketEntity? = null,
    val waitingTickets: List<QueueTicketEntity> = emptyList(),
    val completedCountToday: Int = 0,
    val averageWaitMinutes: Int = 12,
    val feedbacks: List<FeedbackEntity> = emptyList(),
    val averageRating: Double = 5.0,
    val dailyAnalytics: OwnerDailyAnalytics = OwnerDailyAnalytics(),
    val isAddServiceDialogOpen: Boolean = false,
    val isSavingService: Boolean = false,
    val serviceDialogError: String? = null,
    val deletingServiceId: String? = null,
    val servicePendingDelete: ServiceEntity? = null,
    val isCreateShopDialogOpen: Boolean = false,
    val createShopError: String? = null,
    val isQrCounterDialogOpen: Boolean = false,
    val isHoursDialogOpen: Boolean = false,
    val isCoinDiscountDialogOpen: Boolean = false,
    val isSavingShopSettings: Boolean = false,
    val hoursDialogError: String? = null,
    val coinDiscountDialogError: String? = null,
    val shopPendingDelete: ShopEntity? = null,
    val isDeletingShop: Boolean = false,
    val maxShopsAllowed: Int = FREE_MAX_SHOPS,
    val subscriptionActive: Boolean = false,
    val isSelectedShopLockedBySubscription: Boolean = false,
    val extraShopsAboveQuotaCount: Int = 0,
    val isUnlockShopDialogOpen: Boolean = false,
    val ticketPendingPaymentEdit: QueueTicketEntity? = null,
    val isSavingPayment: Boolean = false,
    val ticketPendingUnpaidCompletion: QueueTicketEntity? = null
)

class QueueViewModel(
    private val repository: QueueRepository,
    private val currentUserId: String,
    val speechManager: SpeechManager
) : ViewModel() {

    // Role state: null initially until user selects "Customer" or "Shop Owner"
    private val _userMode = MutableStateFlow<UserMode?>(null)
    val userMode: StateFlow<UserMode?> = _userMode.asStateFlow()

    val openShopsState: StateFlow<UiState<List<ShopEntity>>> = repository.observeOpenShops()
        .map<List<ShopEntity>, UiState<List<ShopEntity>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing open shops", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load live shops"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val allShops: StateFlow<List<ShopEntity>> = openShopsState
        .map { state -> (state as? UiState.Success)?.data ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val ownedShopsState: StateFlow<UiState<List<ShopEntity>>> = repository.observeOwnedShops(currentUserId)
        .map<List<ShopEntity>, UiState<List<ShopEntity>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing owned shops", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load your shops"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val ownedShops: StateFlow<List<ShopEntity>> = ownedShopsState
        .map { state -> (state as? UiState.Success)?.data ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _customerState = MutableStateFlow(CustomerUiState())
    val customerState: StateFlow<CustomerUiState> = _customerState.asStateFlow()

    private val _providerState = MutableStateFlow(ProviderUiState())
    val providerState: StateFlow<ProviderUiState> = _providerState.asStateFlow()

    private val _currentNotification = MutableStateFlow<QueueNotification?>(null)
    val currentNotification: StateFlow<QueueNotification?> = _currentNotification.asStateFlow()

    private val _turnAlertEvents = MutableSharedFlow<TurnAlertEvent>(extraBufferCapacity = 4)
    val turnAlertEvents: SharedFlow<TurnAlertEvent> = _turnAlertEvents.asSharedFlow()

    private val _postBookingAdEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val postBookingAdEvents: SharedFlow<Unit> = _postBookingAdEvents.asSharedFlow()

    private val alertedMilestonesByTicket = mutableMapOf<String, TurnMilestone>()

    private var activeTicketJob: Job? = null
    private var customerServicesJob: Job? = null
    private var shopMonitorJob: Job? = null

    init {
        viewModelScope.launch {
            ownedShopsState.collect { state ->
                when (state) {
                    is UiState.Loading -> {
                        _providerState.update { it.copy(isLoadingOwnedShops = true) }
                    }
                    is UiState.Success -> {
                        val shops = state.data
                        val currentSelectedId = _providerState.value.selectedShop?.id
                        val updatedSelected = shops.firstOrNull { it.id == currentSelectedId } ?: shops.firstOrNull()
                        _providerState.update { current ->
                            val locked = updatedSelected != null &&
                                !canActivateShopWithQuota(updatedSelected.id, shops, current.maxShopsAllowed)
                            val extraCount = (shops.size - current.maxShopsAllowed).coerceAtLeast(0)
                            current.copy(
                                isLoadingOwnedShops = false,
                                selectedShop = updatedSelected,
                                isSelectedShopLockedBySubscription = locked,
                                extraShopsAboveQuotaCount = extraCount
                            )
                        }
                        if (updatedSelected != null && updatedSelected.id != currentSelectedId) {
                            monitorShopQueue(updatedSelected.id)
                        } else if (updatedSelected == null) {
                            shopMonitorJob?.cancel()
                        }
                    }
                    is UiState.Error -> {
                        _providerState.update { it.copy(isLoadingOwnedShops = false) }
                        triggerNotification("Sync Error", state.message, "", isDone = false)
                    }
                }
            }
        }

        // Automatically restore active customer ticket if user was already in a queue
        viewModelScope.launch {
            repository.observeUserSession(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing user session", firestoreError ?: error)
                }
                .collect { session ->
                    val maxShops = session?.effectiveMaxShops ?: FREE_MAX_SHOPS
                    val subActive = session?.subscriptionActive ?: false
                    val shops = ownedShops.value
                    _providerState.update { current ->
                        val locked = current.selectedShop != null &&
                            !canActivateShopWithQuota(current.selectedShop.id, shops, maxShops)
                        val extraCount = (shops.size - maxShops).coerceAtLeast(0)
                        current.copy(
                            maxShopsAllowed = maxShops,
                            subscriptionActive = subActive,
                            isSelectedShopLockedBySubscription = locked,
                            extraShopsAboveQuotaCount = extraCount
                        )
                    }

                    val shopId = session?.activeShopId.orEmpty()
                    val ticketId = session?.activeTicketId.orEmpty()
                    val currentActiveId = _customerState.value.activeTicket?.id
                    if (shopId.isNotBlank() && ticketId.isNotBlank() && ticketId != currentActiveId) {
                        trackCustomerTicket(shopId, ticketId)
                    }
                }
        }

        // Observe customer's personal ticket & receipt history
        viewModelScope.launch {
            repository.observeCustomerHistory(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing customer history", firestoreError ?: error)
                }
                .collect { history ->
                    _customerState.update { it.copy(ticketHistory = history) }
                }
        }

        // Observe central coins wallet & ledger shared across game apps and QueueMe
        viewModelScope.launch {
            repository.observeWallet(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing wallet", firestoreError ?: error)
                }
                .collect { wallet ->
                    _customerState.update { it.copy(wallet = wallet) }
                }
        }

        viewModelScope.launch {
            repository.observeWalletTransactions(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing wallet transactions", firestoreError ?: error)
                }
                .collect { txs ->
                    _customerState.update { it.copy(walletTransactions = txs) }
                }
        }
    }

    fun setUserMode(mode: UserMode) {
        _userMode.value = mode
    }

    fun resetToRoleSelection() {
        _userMode.value = null
    }

    fun resolveShopName(shopId: String): String {
        if (shopId.isBlank()) return "QueueMe Shop"
        return allShops.value.firstOrNull { it.id == shopId }?.name
            ?: ownedShops.value.firstOrNull { it.id == shopId }?.name
            ?: _customerState.value.lookupShop?.takeIf { it.id == shopId }?.name
            ?: _customerState.value.ticketHistory.firstOrNull { it.shopId == shopId }?.shopName
            ?: "QueueMe Shop"
    }

    fun refreshCustomerHistory() {
        val currentHistory = _customerState.value.ticketHistory
        if (_customerState.value.isSyncingHistory || currentHistory.isEmpty()) return
        _customerState.update { it.copy(isSyncingHistory = true) }
        viewModelScope.launch {
            repository.syncCustomerHistoryLive(currentHistory)
            _customerState.update { it.copy(isSyncingHistory = false) }
        }
    }

    fun selectShopForProvider(shop: ShopEntity) {
        val shops = ownedShops.value
        _providerState.update { current ->
            val locked = !canActivateShopWithQuota(shop.id, shops, current.maxShopsAllowed)
            current.copy(
                selectedShop = shop,
                isSelectedShopLockedBySubscription = locked
            )
        }
        monitorShopQueue(shop.id)
    }

    private fun monitorShopQueue(shopId: String) {
        shopMonitorJob?.cancel()
        shopMonitorJob = viewModelScope.launch {
            launch {
                repository.observeTicketsForOwner(shopId, currentUserId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing owner tickets", firestoreError ?: error)
                    }
                    .collect { tickets ->
                        val serving = tickets.firstOrNull { it.ticketStatus == TicketStatus.SERVING }
                        val waiting = tickets.filter { it.ticketStatus == TicketStatus.WAITING }
                        val analytics = computeDailyAnalytics(tickets)
                        _providerState.update {
                            it.copy(
                                servingTicket = serving,
                                waitingTickets = waiting,
                                completedCountToday = analytics.completedCountToday,
                                dailyAnalytics = analytics
                            )
                        }
                    }
            }

            launch {
                repository.observeServicesByShop(shopId, asOwner = true)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing owner services", firestoreError ?: error)
                    }
                    .collect { services ->
                        _providerState.update { it.copy(services = services) }
                    }
            }

            launch {
                repository.observeFeedbacksForOwner(shopId, currentUserId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing owner feedbacks", firestoreError ?: error)
                    }
                    .collect { feedbacks ->
                        val avgRating = if (feedbacks.isNotEmpty()) {
                            feedbacks.map { it.rating }.average()
                        } else 5.0
                        _providerState.update {
                            it.copy(feedbacks = feedbacks, averageRating = avgRating)
                        }
                    }
            }
        }
    }

    // --- Customer Actions ---

    fun searchShopByCode(rawCode: String) {
        val qrPayload = GoogleQrScanner.parseQrPayload(rawCode)
        val cleanCode = qrPayload.shortCode.ifBlank { ShopCodeAllocator.normalizeDigits(rawCode) }
        _customerState.update {
            it.copy(enteredCode = cleanCode, isSearchingCode = true, searchError = null)
        }
        viewModelScope.launch {
            val shopId = qrPayload.shopId
            val shopResult = if (!shopId.isNullOrBlank()) {
                val cachedById = allShops.value.firstOrNull { it.id == shopId }
                if (cachedById != null) {
                    Result.success(cachedById)
                } else {
                    val byId = repository.findShopById(shopId)
                    val matchedById = byId.getOrNull()
                    if (matchedById != null) {
                        Result.success(matchedById)
                    } else if (ShopCodeAllocator.isValidCode(cleanCode)) {
                        repository.findShopByShortCode(cleanCode)
                    } else {
                        byId
                    }
                }
            } else {
                val cachedMatch = allShops.value.firstOrNull { it.shortCode == cleanCode }
                if (cachedMatch != null) {
                    Result.success(cachedMatch)
                } else {
                    repository.findShopByShortCode(cleanCode)
                }
            }

            shopResult.onSuccess { shop ->
                if (shop != null) {
                    subscribeCustomerLookupServices(shop)
                } else {
                    val label = cleanCode.ifBlank { qrPayload.shopId.orEmpty() }
                    _customerState.update {
                        it.copy(
                            lookupShop = null,
                            lookupServices = emptyList(),
                            isSearchingCode = false,
                            searchError = "No active shop found with code $label"
                        )
                    }
                }
            }.onFailure { error ->
                _customerState.update {
                    it.copy(
                        lookupShop = null,
                        lookupServices = emptyList(),
                        isSearchingCode = false,
                        searchError = error.localizedMessage ?: "Failed to search shop"
                    )
                }
            }
        }
    }

    fun selectShopForCustomer(shop: ShopEntity) {
        subscribeCustomerLookupServices(shop)
    }

    private fun subscribeCustomerLookupServices(shop: ShopEntity) {
        customerServicesJob?.cancel()
        _customerState.update {
            it.copy(
                lookupShop = shop,
                enteredCode = shop.shortCode,
                isSearchingCode = false,
                searchError = null
            )
        }
        customerServicesJob = viewModelScope.launch {
            repository.observeServicesByShop(shop.id, asOwner = false)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing shop services", firestoreError ?: error)
                }
                .collect { services ->
                    _customerState.update { it.copy(lookupServices = services) }
                }
        }
    }

    fun clearCustomerSearch() {
        customerServicesJob?.cancel()
        _customerState.update {
            it.copy(
                lookupShop = null,
                lookupServices = emptyList(),
                enteredCode = "",
                searchError = null
            )
        }
    }

    fun joinQueue(
        shop: ShopEntity,
        customerName: String,
        customerPhone: String,
        customerNote: String,
        selectedItems: List<Pair<ServiceEntity, Double>>,
        useCoins: Boolean = false
    ) {
        val trimmedName = customerName.trim()
        if (trimmedName.isBlank()) return

        if (!shop.isOpenForBooking) {
            triggerNotification(
                title = "Shop Currently Closed",
                message = "${shop.name} is outside working hours (${shop.formattedWorkingHours}).",
                ticketNumber = ""
            )
            return
        }

        val nonZeroItems = selectedItems
            .map { (svc, qty) -> svc to roundQuantity(qty) }
            .filter { it.second > 0.0 }
        val primaryService = nonZeroItems.firstOrNull()?.first
        val formattedSummary = when {
            nonZeroItems.isEmpty() -> "General Walk-in"
            nonZeroItems.size == 1 && !nonZeroItems[0].first.serviceUnit.isMeasurable && nonZeroItems[0].second == 1.0 ->
                nonZeroItems[0].first.name
            else -> nonZeroItems.joinToString(", ") { (svc, qty) ->
                if (svc.serviceUnit.isMeasurable) {
                    "${formatQuantityNumber(qty)} ${svc.serviceUnit.shortLabel} ${svc.name}"
                } else {
                    "${formatQuantityNumber(qty)}x ${svc.name}"
                }
            }.take(300)
        }
        val totalQuantity = if (nonZeroItems.isEmpty()) {
            1.0
        } else {
            roundQuantity(nonZeroItems.sumOf { it.second }).coerceIn(0.01, 999.0)
        }
        val totalPrice = nonZeroItems.sumOf { (svc, qty) -> svc.price * qty }
        val totalDuration = if (nonZeroItems.isEmpty()) {
            15
        } else {
            nonZeroItems.sumOf { (svc, qty) ->
                if (svc.serviceUnit.isMeasurable) {
                    svc.durationMinutes.toDouble()
                } else {
                    svc.durationMinutes * qty
                }
            }.roundToInt().coerceIn(1, 1440)
        }

        viewModelScope.launch {
            val result = repository.joinQueue(
                shopId = shop.id,
                customerName = trimmedName,
                customerPhone = customerPhone,
                serviceId = primaryService?.id,
                serviceName = formattedSummary,
                serviceDurationMinutes = totalDuration,
                customerNote = customerNote,
                totalQuantity = totalQuantity,
                totalPrice = totalPrice,
                useCoins = useCoins
            )
            result.onSuccess { ticket ->
                clearCustomerSearch()
                trackCustomerTicket(shop.id, ticket.id)
                _postBookingAdEvents.tryEmit(Unit)
                val coinMessage = if (ticket.coinsRedeemed > 0L) {
                    "Your token is ${ticket.formattedToken} (${ticket.coinsRedeemed} coins applied)."
                } else {
                    "Your token is ${ticket.formattedToken}. Relax, we'll notify you!"
                }
                triggerNotification(
                    title = "Joined Queue at ${shop.name}",
                    message = coinMessage,
                    ticketNumber = ticket.formattedToken
                )
            }.onFailure { error ->
                triggerNotification(
                    title = "Could Not Join Queue",
                    message = error.localizedMessage ?: "Please check your connection and try again.",
                    ticketNumber = ""
                )
            }
        }
    }

    fun trackCustomerTicket(shopId: String, ticketId: String) {
        activeTicketJob?.cancel()
        activeTicketJob = viewModelScope.launch {
            combine(
                repository.observeTicket(shopId, ticketId),
                repository.observeShop(shopId)
            ) { ticket, shop -> ticket to shop }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing active customer ticket", firestoreError ?: error)
                }
                .collect { (ticket, shop) ->
                    val shopDisplayName = shop?.name ?: resolveShopName(shopId)

                    if (ticket != null) {
                        val existingHistory = _customerState.value.ticketHistory.firstOrNull { it.ticketId == ticket.id }
                        if (existingHistory != null && (
                                existingHistory.status != ticket.ticketStatus.name ||
                                existingHistory.paymentStatus != ticket.ticketPaymentStatus.name ||
                                existingHistory.paymentMethod != ticket.ticketPaymentMethod.name
                            )
                        ) {
                            launch { repository.syncTicketHistoryFromTicket(ticket) }
                        }
                    }

                    if (ticket != null && (ticket.ticketStatus == TicketStatus.WAITING || ticket.ticketStatus == TicketStatus.SERVING)) {
                        val prevStatus = _customerState.value.activeTicket?.ticketStatus
                        val peopleAhead = if (ticket.ticketStatus == TicketStatus.WAITING) {
                            val servingNum = shop?.currentServingNumber ?: 0
                            val maxWaitingAhead = ((shop?.activeWaitingCount ?: 1) - 1).coerceAtLeast(0)
                            (ticket.ticketNumber - servingNum - 1).coerceIn(0, maxWaitingAhead)
                        } else 0

                        _customerState.update {
                            it.copy(activeTicket = ticket, peopleAhead = peopleAhead)
                        }

                        if (ticket.ticketStatus == TicketStatus.SERVING) {
                            if (alertedMilestonesByTicket[ticket.id] != TurnMilestone.NOW_SERVING) {
                                alertedMilestonesByTicket[ticket.id] = TurnMilestone.NOW_SERVING
                                _turnAlertEvents.tryEmit(
                                    TurnAlertEvent(
                                        ticketId = ticket.id,
                                        shopName = shopDisplayName,
                                        formattedToken = ticket.formattedToken,
                                        milestone = TurnMilestone.NOW_SERVING,
                                        peopleAhead = 0
                                    )
                                )
                            }
                        } else if (peopleAhead == 1) {
                            val previousMilestone = alertedMilestonesByTicket[ticket.id]
                            if (previousMilestone == null || previousMilestone == TurnMilestone.NONE) {
                                alertedMilestonesByTicket[ticket.id] = TurnMilestone.NEXT_IN_LINE
                                _turnAlertEvents.tryEmit(
                                    TurnAlertEvent(
                                        ticketId = ticket.id,
                                        shopName = shopDisplayName,
                                        formattedToken = ticket.formattedToken,
                                        milestone = TurnMilestone.NEXT_IN_LINE,
                                        peopleAhead = peopleAhead
                                    )
                                )
                                triggerNotification(
                                    title = "You're Next in Line!",
                                    message = "Only 1 person ahead for ${ticket.formattedToken} at $shopDisplayName.",
                                    ticketNumber = ticket.formattedToken
                                )
                            }
                        }

                        if (prevStatus != null && prevStatus != ticket.ticketStatus) {
                            if (ticket.ticketStatus == TicketStatus.SERVING) {
                                speechManager.announceDone(ticket.formattedToken, ticket.customerName)
                                triggerNotification(
                                    title = "It's your turn!",
                                    message = "Please proceed to the counter. Ticket ${ticket.formattedToken}",
                                    ticketNumber = ticket.formattedToken,
                                    isDone = true
                                )
                            }
                        }
                    } else if (ticket != null && ticket.ticketStatus == TicketStatus.COMPLETED) {
                        val wasTracking = _customerState.value.activeTicket?.id == ticket.id
                        if (wasTracking) {
                            speechManager.announceDone(ticket.formattedToken, ticket.customerName)
                            triggerNotification(
                                title = "Service Completed",
                                message = "It's done bro! How was your experience?",
                                ticketNumber = ticket.formattedToken,
                                isDone = true
                            )
                            _customerState.update {
                                it.copy(
                                    activeTicket = null,
                                    peopleAhead = 0,
                                    showRatingDialog = true,
                                    completedTicketForFeedback = ticket
                                )
                            }
                        } else {
                            _customerState.update { it.copy(activeTicket = null, peopleAhead = 0) }
                        }
                        repository.clearActiveTicketSession()
                        activeTicketJob?.cancel()
                    } else {
                        _customerState.update { it.copy(activeTicket = null, peopleAhead = 0) }
                        if (ticket != null && ticket.ticketStatus == TicketStatus.CANCELLED) {
                            repository.clearActiveTicketSession()
                        }
                        activeTicketJob?.cancel()
                    }
                }
        }
    }

    fun leaveCustomerQueue() {
        val activeTicket = _customerState.value.activeTicket ?: return
        activeTicketJob?.cancel()
        _customerState.update { it.copy(activeTicket = null, peopleAhead = 0) }
        viewModelScope.launch {
            repository.cancelTicketAsCustomer(activeTicket.shopId, activeTicket.id)
                .onSuccess { refundedCoins ->
                    val message = if (refundedCoins > 0L) {
                        "You have left the queue and $refundedCoins coins were refunded to your wallet."
                    } else {
                        "You have left the queue."
                    }
                    triggerNotification(
                        title = "Left Queue",
                        message = message,
                        ticketNumber = ""
                    )
                }
                .onFailure { error ->
                    triggerNotification(
                        title = "Could Not Leave Queue",
                        message = error.localizedMessage ?: "Please try again.",
                        ticketNumber = ""
                    )
                }
        }
    }

    fun dismissRatingDialog() {
        _customerState.update {
            it.copy(showRatingDialog = false, completedTicketForFeedback = null)
        }
    }

    fun submitFeedback(rating: Int, comment: String) {
        val ticket = _customerState.value.completedTicketForFeedback ?: return
        viewModelScope.launch {
            repository.submitFeedback(
                shopId = ticket.shopId,
                shopOwnerId = ticket.shopOwnerId,
                ticketId = ticket.id,
                customerName = ticket.customerName,
                rating = rating,
                comment = comment
            ).onSuccess {
                dismissRatingDialog()
                triggerNotification(
                    title = "Feedback Submitted",
                    message = "Thank you for rating your visit!",
                    ticketNumber = ticket.formattedToken
                )
            }.onFailure { error ->
                triggerNotification(
                    title = "Feedback Failed",
                    message = error.localizedMessage ?: "Could not save review.",
                    ticketNumber = ticket.formattedToken
                )
            }
        }
    }

    // --- Provider Actions ---

    fun callNextCustomer() {
        val shop = _providerState.value.selectedShop ?: return
        val currentServing = _providerState.value.servingTicket
        val waitingTickets = _providerState.value.waitingTickets
        if (waitingTickets.isEmpty()) return

        val nextTicket = waitingTickets.first()

        viewModelScope.launch {
            if (currentServing != null) {
                repository.updateTicketStatus(shop.id, currentServing.id, TicketStatus.COMPLETED)
            }
            repository.updateTicketStatus(shop.id, nextTicket.id, TicketStatus.SERVING)
                .onSuccess {
                    speechManager.announceDone(nextTicket.formattedToken, nextTicket.customerName)
                    triggerNotification(
                        title = "Now Serving: ${nextTicket.formattedToken}",
                        message = "It's done bro! Called ${nextTicket.customerName} to counter.",
                        ticketNumber = nextTicket.formattedToken,
                        isDone = true
                    )
                }
                .onFailure { error ->
                    triggerNotification("Action Failed", error.localizedMessage ?: "Could not call next customer", "")
                }
        }
    }

    fun requestEditTicketPayment(ticket: QueueTicketEntity) {
        _providerState.update { it.copy(ticketPendingPaymentEdit = ticket) }
    }

    fun dismissEditTicketPayment() {
        if (!_providerState.value.isSavingPayment) {
            _providerState.update { it.copy(ticketPendingPaymentEdit = null) }
        }
    }

    fun updateTicketPayment(
        ticket: QueueTicketEntity,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod
    ) {
        if (_providerState.value.isSavingPayment) return
        _providerState.update { it.copy(isSavingPayment = true) }
        viewModelScope.launch {
            repository.updateTicketPayment(
                shopId = ticket.shopId,
                ticketId = ticket.id,
                paymentStatus = paymentStatus,
                paymentMethod = paymentMethod
            ).onSuccess {
                _providerState.update {
                    it.copy(isSavingPayment = false, ticketPendingPaymentEdit = null)
                }
                triggerNotification(
                    title = if (paymentStatus == PaymentStatus.PAID) {
                        "Payment Confirmed (${paymentMethod.displayLabel()})"
                    } else {
                        "Marked Unpaid"
                    },
                    message = "Ticket ${ticket.formattedToken} (${ticket.customerName}) updated.",
                    ticketNumber = ticket.formattedToken
                )
            }.onFailure { error ->
                _providerState.update { it.copy(isSavingPayment = false) }
                triggerNotification(
                    title = "Payment Update Failed",
                    message = error.localizedMessage ?: "Could not update payment status.",
                    ticketNumber = ticket.formattedToken
                )
            }
        }
    }

    fun markCurrentServingDone() {
        val currentServing = _providerState.value.servingTicket ?: return
        if (currentServing.totalPrice > 0.0 && currentServing.ticketPaymentStatus == PaymentStatus.UNPAID) {
            _providerState.update { it.copy(ticketPendingUnpaidCompletion = currentServing) }
            return
        }
        completeServingWithPayment(paymentMethod = null)
    }

    fun dismissUnpaidCompletionDialog() {
        _providerState.update { it.copy(ticketPendingUnpaidCompletion = null) }
    }

    fun completeServingWithPayment(paymentMethod: PaymentMethod?) {
        val shop = _providerState.value.selectedShop ?: return
        val currentServing = _providerState.value.ticketPendingUnpaidCompletion
            ?: _providerState.value.servingTicket
            ?: return
        _providerState.update { it.copy(ticketPendingUnpaidCompletion = null) }
        viewModelScope.launch {
            repository.updateTicketStatus(
                shopId = shop.id,
                ticketId = currentServing.id,
                newStatus = TicketStatus.COMPLETED,
                confirmPaymentMethod = paymentMethod
            )
                .onSuccess {
                    speechManager.announceDone(currentServing.formattedToken, currentServing.customerName)
                    val paymentSuffix = if (paymentMethod != null && paymentMethod != PaymentMethod.NONE) {
                        " & paid via ${paymentMethod.displayLabel()}"
                    } else {
                        ""
                    }
                    triggerNotification(
                        title = "Ticket Completed",
                        message = "It's done bro! ${currentServing.formattedToken} completed$paymentSuffix.",
                        ticketNumber = currentServing.formattedToken,
                        isDone = true
                    )
                }
                .onFailure { error ->
                    triggerNotification("Action Failed", error.localizedMessage ?: "Could not complete ticket", "")
                }
        }
    }

    fun delayTicket(ticket: QueueTicketEntity, extraMinutes: Int = 5) {
        viewModelScope.launch {
            repository.delayTicket(ticket.shopId, ticket.id, ticket.estimatedWaitMinutes, extraMinutes)
                .onFailure { error ->
                    triggerNotification("Delay Failed", error.localizedMessage ?: "Could not update wait time", "")
                }
        }
    }

    fun markNoShow(ticket: QueueTicketEntity) {
        viewModelScope.launch {
            repository.updateTicketStatus(ticket.shopId, ticket.id, TicketStatus.CANCELLED)
                .onSuccess {
                    triggerNotification(
                        title = "Marked No-Show",
                        message = "Ticket ${ticket.formattedToken} cancelled.",
                        ticketNumber = ticket.formattedToken
                    )
                }
                .onFailure { error ->
                    triggerNotification("Action Failed", error.localizedMessage ?: "Could not mark no-show", "")
                }
        }
    }

    fun createNewShop(
        name: String,
        category: String,
        description: String,
        shortCode: String,
        avgWaitPerPerson: Int,
        workingDays: List<String> = DEFAULT_WORKING_DAYS,
        openTime: String = DEFAULT_OPEN_TIME,
        closeTime: String = DEFAULT_CLOSE_TIME
    ) {
        if (name.isBlank()) return
        _providerState.update { it.copy(isCreatingShop = true, createShopError = null) }
        viewModelScope.launch {
            val cleanRequestedCode = ShopCodeAllocator.normalizeDigits(shortCode)
            val existingCodes = allShops.value.map { it.shortCode }.toSet()

            repository.createShop(
                name = name,
                category = category,
                description = description,
                shortCode = cleanRequestedCode,
                avgWaitPerPerson = avgWaitPerPerson,
                workingDays = workingDays,
                openTime = openTime,
                closeTime = closeTime,
                knownUsedCodes = existingCodes
            ).onSuccess { newShop ->
                repository.addService(
                    shopId = newShop.id,
                    name = "Standard Service",
                    durationMinutes = avgWaitPerPerson.coerceIn(1, 480),
                    price = 20.0,
                    description = "Standard walk-in appointment",
                    shopAcceptingQueue = newShop.acceptingQueue
                )
                selectShopForProvider(newShop)
                _providerState.update {
                    it.copy(
                        isCreateShopDialogOpen = false,
                        isCreatingShop = false,
                        createShopError = null
                    )
                }
                triggerNotification(
                    title = "Shop Live Across Devices!",
                    message = "${newShop.name} is ready. Share code ${newShop.shortCode} or counter QR.",
                    ticketNumber = newShop.shortCode
                )
            }.onFailure { error ->
                val hitLimit = error is ShopLimitReachedException
                val keepDialogOpen = !hitLimit && (error is ShopCodeAlreadyTakenException || _providerState.value.isCreateShopDialogOpen)
                _providerState.update {
                    it.copy(
                        isCreatingShop = false,
                        isCreateShopDialogOpen = keepDialogOpen,
                        createShopError = if (hitLimit) null else (error.localizedMessage ?: "Could not create shop"),
                        isUnlockShopDialogOpen = hitLimit
                    )
                }
                triggerNotification(
                    title = if (hitLimit) "Shop Limit Reached" else "Shop Creation Failed",
                    message = error.localizedMessage ?: "Could not create shop",
                    ticketNumber = ""
                )
            }
        }
    }

    fun createDemoBarbershopForOwner() {
        val allowed = _providerState.value.maxShopsAllowed
        if (ownedShops.value.size >= allowed) {
            _providerState.update { it.copy(isUnlockShopDialogOpen = true) }
            return
        }
        _providerState.update { it.copy(isCreatingShop = true, createShopError = null) }
        viewModelScope.launch {
            val existingCodes = allShops.value.map { it.shortCode }.toSet()
            repository.createSampleBarbershopForOwner(knownUsedCodes = existingCodes)
                .onSuccess { shop ->
                    selectShopForProvider(shop)
                    _providerState.update { it.copy(isCreatingShop = false) }
                    triggerNotification(
                        title = "Demo Shop Ready",
                        message = "${shop.name} live on code ${shop.shortCode}.",
                        ticketNumber = shop.shortCode
                    )
                }
                .onFailure { error ->
                    val hitLimit = error is ShopLimitReachedException
                    _providerState.update {
                        it.copy(
                            isCreatingShop = false,
                            isUnlockShopDialogOpen = hitLimit
                        )
                    }
                    triggerNotification("Failed", error.localizedMessage ?: "Could not create demo shop", "")
                }
        }
    }

    fun addNewService(
        name: String,
        duration: Int,
        price: Double,
        description: String,
        unit: ServiceUnit = ServiceUnit.ITEM
    ) {
        val shop = _providerState.value.selectedShop ?: run {
            _providerState.update {
                it.copy(isSavingService = false, serviceDialogError = "No active shop selected.")
            }
            return
        }
        if (_providerState.value.isSavingService) return
        _providerState.update { it.copy(isSavingService = true, serviceDialogError = null) }

        viewModelScope.launch {
            repository.addService(
                shopId = shop.id,
                name = name,
                durationMinutes = duration,
                price = price,
                description = description,
                shopAcceptingQueue = shop.acceptingQueue,
                unit = unit
            ).onSuccess { created ->
                _providerState.update {
                    it.copy(
                        isSavingService = false,
                        serviceDialogError = null,
                        isAddServiceDialogOpen = false
                    )
                }
                triggerNotification(
                    title = "Service Added",
                    message = "${created.name} is now available on your menu.",
                    ticketNumber = shop.shortCode
                )
            }.onFailure { error ->
                val message = error.localizedMessage ?: "Could not save service. Please try again."
                _providerState.update {
                    it.copy(
                        isSavingService = false,
                        serviceDialogError = message
                    )
                }
                triggerNotification("Add Service Failed", message, "")
            }
        }
    }

    fun requestDeleteService(service: ServiceEntity) {
        _providerState.update { it.copy(servicePendingDelete = service) }
    }

    fun dismissDeleteService() {
        _providerState.update { it.copy(servicePendingDelete = null) }
    }

    fun confirmDeleteService() {
        val service = _providerState.value.servicePendingDelete ?: return
        val targetShopId = service.shopId.ifBlank { _providerState.value.selectedShop?.id.orEmpty() }
        _providerState.update { it.copy(servicePendingDelete = null, deletingServiceId = service.id) }
        viewModelScope.launch {
            repository.deleteService(targetShopId, service.id)
                .onSuccess {
                    _providerState.update { it.copy(deletingServiceId = null) }
                    triggerNotification(
                        title = "Service Removed",
                        message = "${service.name} has been removed from your menu.",
                        ticketNumber = ""
                    )
                }
                .onFailure { error ->
                    _providerState.update { it.copy(deletingServiceId = null) }
                    triggerNotification("Delete Failed", error.localizedMessage ?: "Could not delete service", "")
                }
        }
    }

    fun saveShopScheduleAndStatus(
        workingDays: List<String>,
        openTime: String,
        closeTime: String,
        acceptingQueue: Boolean
    ) {
        val shop = _providerState.value.selectedShop ?: return
        if (_providerState.value.isSavingShopSettings) return
        if (acceptingQueue && !canActivateShopWithQuota(shop.id, ownedShops.value, _providerState.value.maxShopsAllowed)) {
            _providerState.update {
                it.copy(
                    isHoursDialogOpen = false,
                    hoursDialogError = null,
                    isUnlockShopDialogOpen = true
                )
            }
            triggerNotification(
                title = "Subscription Required",
                message = "${shop.name} is paused until your 2-Shop Pro subscription is active.",
                ticketNumber = shop.shortCode
            )
            return
        }
        _providerState.update { it.copy(isSavingShopSettings = true, hoursDialogError = null) }
        viewModelScope.launch {
            repository.updateShopScheduleAndStatus(
                shopId = shop.id,
                workingDays = workingDays,
                openTime = openTime,
                closeTime = closeTime,
                acceptingQueue = acceptingQueue
            ).onSuccess {
                _providerState.update {
                    it.copy(
                        isSavingShopSettings = false,
                        hoursDialogError = null,
                        isHoursDialogOpen = false
                    )
                }
                triggerNotification(
                    title = if (acceptingQueue) "Queue Open" else "Queue Paused",
                    message = "Hours & status updated for ${shop.name}.",
                    ticketNumber = shop.shortCode
                )
            }.onFailure { error ->
                val hitLimit = error is ShopLimitReachedException
                val message = error.localizedMessage ?: "Could not update shop hours"
                _providerState.update {
                    it.copy(
                        isSavingShopSettings = false,
                        isHoursDialogOpen = !hitLimit && it.isHoursDialogOpen,
                        hoursDialogError = if (hitLimit) null else message,
                        isUnlockShopDialogOpen = hitLimit || it.isUnlockShopDialogOpen
                    )
                }
                triggerNotification(
                    title = if (hitLimit) "Subscription Required" else "Update Failed",
                    message = message,
                    ticketNumber = ""
                )
            }
        }
    }

    fun toggleShopAcceptingQueue(accepting: Boolean) {
        val shop = _providerState.value.selectedShop ?: return
        if (_providerState.value.isSavingShopSettings) return
        if (accepting && !canActivateShopWithQuota(shop.id, ownedShops.value, _providerState.value.maxShopsAllowed)) {
            _providerState.update { it.copy(isUnlockShopDialogOpen = true) }
            triggerNotification(
                title = "Subscription Required",
                message = "${shop.name} is paused until you subscribe to 2-Shop Pro.",
                ticketNumber = shop.shortCode
            )
            return
        }
        _providerState.update { it.copy(isSavingShopSettings = true, hoursDialogError = null) }
        viewModelScope.launch {
            repository.updateShopAcceptingQueue(
                shopId = shop.id,
                acceptingQueue = accepting
            ).onSuccess {
                _providerState.update { state ->
                    val updatedSelected = if (state.selectedShop?.id == shop.id) {
                        state.selectedShop.copy(acceptingQueue = accepting)
                    } else {
                        state.selectedShop
                    }
                    state.copy(
                        isSavingShopSettings = false,
                        hoursDialogError = null,
                        selectedShop = updatedSelected
                    )
                }
                triggerNotification(
                    title = if (accepting) "Queue Open" else "Queue Paused",
                    message = if (accepting) {
                        "${shop.name} is now open for customers."
                    } else {
                        "${shop.name} is paused and no longer accepting new entries."
                    },
                    ticketNumber = shop.shortCode
                )
            }.onFailure { error ->
                val hitLimit = error is ShopLimitReachedException
                val message = error.localizedMessage ?: "Could not update shop status"
                _providerState.update {
                    it.copy(
                        isSavingShopSettings = false,
                        isUnlockShopDialogOpen = hitLimit || it.isUnlockShopDialogOpen
                    )
                }
                triggerNotification(
                    title = if (hitLimit) "Subscription Required" else "Status Update Failed",
                    message = message,
                    ticketNumber = ""
                )
            }
        }
    }

    fun requestDeleteShop(shop: ShopEntity) {
        _providerState.update { it.copy(shopPendingDelete = shop) }
    }

    fun dismissDeleteShop() {
        if (!_providerState.value.isDeletingShop) {
            _providerState.update { it.copy(shopPendingDelete = null) }
        }
    }

    fun confirmDeleteShop() {
        val shop = _providerState.value.shopPendingDelete ?: return
        if (_providerState.value.isDeletingShop) return
        _providerState.update { it.copy(isDeletingShop = true) }
        viewModelScope.launch {
            repository.deleteShop(shop.id)
                .onSuccess {
                    _providerState.update {
                        it.copy(
                            isDeletingShop = false,
                            shopPendingDelete = null
                        )
                    }
                    triggerNotification(
                        title = "Shop Deleted",
                        message = "${shop.name} and its queue records were permanently deleted.",
                        ticketNumber = ""
                    )
                }
                .onFailure { error ->
                    _providerState.update {
                        it.copy(
                            isDeletingShop = false,
                            shopPendingDelete = null
                        )
                    }
                    triggerNotification(
                        title = "Delete Shop Failed",
                        message = error.localizedMessage ?: "Could not delete shop",
                        ticketNumber = ""
                    )
                }
        }
    }

    fun setAddServiceDialogOpen(open: Boolean) {
        _providerState.update {
            it.copy(
                isAddServiceDialogOpen = open,
                serviceDialogError = if (open) null else it.serviceDialogError
            )
        }
    }

    fun requestOpenCreateShop() {
        val used = ownedShops.value.size
        val allowed = _providerState.value.maxShopsAllowed
        if (used < allowed) {
            _providerState.update {
                it.copy(isCreateShopDialogOpen = true, isUnlockShopDialogOpen = false)
            }
        } else {
            _providerState.update {
                it.copy(isCreateShopDialogOpen = false, isUnlockShopDialogOpen = true)
            }
        }
    }

    fun setCreateShopDialogOpen(open: Boolean) {
        if (open) {
            _providerState.update { it.copy(createShopError = null) }
            requestOpenCreateShop()
        } else {
            _providerState.update { it.copy(isCreateShopDialogOpen = false, createShopError = null) }
        }
    }

    fun setUnlockShopDialogOpen(open: Boolean) {
        _providerState.update { it.copy(isUnlockShopDialogOpen = open) }
    }

    suspend fun syncSubscriptionEntitlement(
        isSubscribed: Boolean,
        purchaseToken: String?
    ): Result<Int> {
        val result = repository.syncSubscriptionEntitlement(isSubscribed, purchaseToken)
        result.onSuccess { syncResult ->
            val wasWaitingToUnlock = _providerState.value.isUnlockShopDialogOpen
            val shops = ownedShops.value
            _providerState.update { current ->
                val locked = current.selectedShop != null &&
                    !canActivateShopWithQuota(current.selectedShop.id, shops, syncResult.maxShopsAllowed)
                val extraCount = (shops.size - syncResult.maxShopsAllowed).coerceAtLeast(0)
                current.copy(
                    maxShopsAllowed = syncResult.maxShopsAllowed,
                    subscriptionActive = syncResult.subscriptionActive,
                    isSelectedShopLockedBySubscription = locked,
                    extraShopsAboveQuotaCount = extraCount,
                    isUnlockShopDialogOpen = if (syncResult.subscriptionActive) false else current.isUnlockShopDialogOpen,
                    isCreateShopDialogOpen = if (
                        syncResult.subscriptionActive &&
                        wasWaitingToUnlock &&
                        shops.size < syncResult.maxShopsAllowed
                    ) true else current.isCreateShopDialogOpen
                )
            }
            if (syncResult.subscriptionActive && wasWaitingToUnlock) {
                triggerNotification(
                    title = "2-Shop Pro Active!",
                    message = "You can now run up to ${syncResult.maxShopsAllowed} active shops simultaneously.",
                    ticketNumber = ""
                )
            } else if (!syncResult.subscriptionActive && syncResult.pausedExtraShopsCount > 0) {
                triggerNotification(
                    title = "Extra Shop Paused",
                    message = "Your 2-Shop Pro subscription ended, so ${syncResult.pausedExtraShopsCount} extra shop(s) were paused until you resubscribe.",
                    ticketNumber = ""
                )
            }
        }
        return result.map { it.maxShopsAllowed }
    }

    fun setHoursDialogOpen(open: Boolean) {
        _providerState.update {
            it.copy(
                isHoursDialogOpen = open,
                hoursDialogError = if (open) null else it.hoursDialogError
            )
        }
    }

    fun setCoinDiscountDialogOpen(open: Boolean) {
        _providerState.update {
            it.copy(
                isCoinDiscountDialogOpen = open,
                coinDiscountDialogError = if (open) null else it.coinDiscountDialogError
            )
        }
    }

    fun saveShopCoinDiscountSettings(
        acceptsCoinDiscount: Boolean,
        maxCoinDiscountPercent: Int
    ) {
        val shop = _providerState.value.selectedShop ?: return
        if (_providerState.value.isSavingShopSettings) return
        val safePercent = maxCoinDiscountPercent.coerceIn(5, 50)
        _providerState.update { it.copy(isSavingShopSettings = true, coinDiscountDialogError = null) }
        viewModelScope.launch {
            repository.updateShopCoinDiscountSettings(
                shopId = shop.id,
                acceptsCoinDiscount = acceptsCoinDiscount,
                maxCoinDiscountPercent = safePercent
            ).onSuccess {
                _providerState.update { state ->
                    val updatedSelected = if (state.selectedShop?.id == shop.id) {
                        state.selectedShop.copy(
                            acceptsCoinDiscount = acceptsCoinDiscount,
                            maxCoinDiscountPercent = safePercent,
                            coinsPerCurrencyUnit = COINS_PER_CURRENCY_UNIT
                        )
                    } else {
                        state.selectedShop
                    }
                    state.copy(
                        isSavingShopSettings = false,
                        isCoinDiscountDialogOpen = false,
                        coinDiscountDialogError = null,
                        selectedShop = updatedSelected
                    )
                }
                triggerNotification(
                    title = if (acceptsCoinDiscount) "Coin Discounts Enabled" else "Coin Discounts Disabled",
                    message = if (acceptsCoinDiscount) {
                        "${shop.name} now accepts game coins up to $safePercent% off."
                    } else {
                        "Game coin discounts turned off for ${shop.name}."
                    },
                    ticketNumber = shop.shortCode
                )
            }.onFailure { error ->
                val message = error.localizedMessage ?: "Could not save coin discount settings."
                _providerState.update {
                    it.copy(
                        isSavingShopSettings = false,
                        coinDiscountDialogError = message
                    )
                }
                triggerNotification("Save Failed", message, "")
            }
        }
    }

    fun setQrCounterDialogOpen(open: Boolean) {
        _providerState.update { it.copy(isQrCounterDialogOpen = open) }
    }

    private fun triggerNotification(
        title: String,
        message: String,
        ticketNumber: String,
        isDone: Boolean = false
    ) {
        val notification = QueueNotification(
            title = title,
            message = message,
            ticketNumber = ticketNumber,
            isDoneAnnouncement = isDone
        )
        _currentNotification.value = notification
        viewModelScope.launch {
            delay(5000)
            if (_currentNotification.value?.id == notification.id) {
                _currentNotification.value = null
            }
        }
    }

    fun dismissNotification() {
        _currentNotification.value = null
    }

    override fun onCleared() {
        super.onCleared()
        speechManager.shutdown()
    }

    private companion object {
        const val TAG = "QueueVM"
    }
}
