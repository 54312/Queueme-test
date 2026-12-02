package com.example.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.Locale
import kotlin.coroutines.resume

data class ShopBillingUiState(
    val isConnecting: Boolean = false,
    val isBillingAvailable: Boolean = false,
    val isLoadingProduct: Boolean = false,
    val isPurchasing: Boolean = false,
    val productId: String = ShopBillingManager.EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID,
    val productTitle: String = "2-Shop Pro Subscription",
    val productDescription: String = "Subscribe to run up to 2 shops simultaneously. If cancelled or expired, your extra shop pauses safely until you resubscribe.",
    val formattedPrice: String? = null,
    val billingPeriodLabel: String? = null,
    val formattedPriceWithPeriod: String? = null,
    val isSubscribed: Boolean = false,
    val hasPendingPurchase: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class ShopBillingManager(
    context: Context,
    private val coroutineScope: CoroutineScope,
    private val onSubscriptionStateSynced: suspend (isSubscribed: Boolean, purchaseToken: String?) -> Result<Int>
) {
    private val appContext = context.applicationContext
    private val _uiState = MutableStateFlow(ShopBillingUiState())
    val uiState: StateFlow<ShopBillingUiState> = _uiState.asStateFlow()

    @Volatile
    private var extraShopProductDetails: ProductDetails? = null

    @Volatile
    private var selectedOfferToken: String? = null

    private val activeTokenSyncs = Collections.synchronizedSet(mutableSetOf<String>())

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (!purchases.isNullOrEmpty()) {
                    handleUpdatedPurchases(purchases)
                } else {
                    _uiState.update { it.copy(isPurchasing = false) }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _uiState.update {
                    it.copy(
                        isPurchasing = false,
                        errorMessage = null,
                        statusMessage = "Subscription cancelled."
                    )
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                _uiState.update {
                    it.copy(
                        isPurchasing = false,
                        statusMessage = "Syncing your existing Google Play subscription..."
                    )
                }
                queryActiveSubscriptions()
            }
            else -> {
                Log.w(TAG, "Billing update failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                _uiState.update {
                    it.copy(
                        isPurchasing = false,
                        errorMessage = friendlyBillingError(billingResult)
                    )
                }
            }
        }
    }

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(purchasesUpdatedListener)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .enableAutoServiceReconnection()
        .build()

    fun connectAndRefresh() {
        if (billingClient.isReady) {
            queryExtraShopProduct()
            queryActiveSubscriptions()
            return
        }
        if (_uiState.value.isConnecting) return

        _uiState.update { it.copy(isConnecting = true, errorMessage = null) }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isBillingAvailable = true,
                            errorMessage = null
                        )
                    }
                    queryExtraShopProduct()
                    queryActiveSubscriptions()
                } else {
                    Log.w(TAG, "Play Billing setup failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isBillingAvailable = false,
                            isLoadingProduct = false,
                            errorMessage = friendlyBillingError(billingResult)
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                _uiState.update { it.copy(isConnecting = false, isBillingAvailable = false) }
            }
        })
    }

    fun refreshOnResume() {
        if (billingClient.isReady) {
            queryActiveSubscriptions()
            if (extraShopProductDetails == null || selectedOfferToken.isNullOrBlank()) {
                queryExtraShopProduct()
            }
        } else {
            connectAndRefresh()
        }
    }

    fun queryExtraShopProduct() {
        if (!billingClient.isReady) {
            connectAndRefresh()
            return
        }
        _uiState.update { it.copy(isLoadingProduct = true, errorMessage = null) }

        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        billingClient.queryProductDetailsAsync(params) { billingResult, queryProductDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = queryProductDetailsResult.productDetailsList
                    .firstOrNull { it.productId == EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID }
                extraShopProductDetails = details
                if (details != null) {
                    val offer = details.subscriptionOfferDetails
                        ?.firstOrNull { !it.offerToken.isNullOrBlank() }
                    selectedOfferToken = offer?.offerToken?.takeIf { it.isNotBlank() }

                    val recurringPhase = offer?.pricingPhases?.pricingPhaseList?.lastOrNull()
                    val price = recurringPhase?.formattedPrice
                    val periodLabel = formatBillingPeriod(recurringPhase?.billingPeriod)
                    val combinedPrice = when {
                        price != null && periodLabel != null -> "$price $periodLabel"
                        price != null -> price
                        else -> null
                    }

                    _uiState.update {
                        it.copy(
                            isLoadingProduct = false,
                            isBillingAvailable = true,
                            productTitle = details.name.ifBlank { "2-Shop Pro Subscription" },
                            productDescription = details.description.ifBlank { it.productDescription },
                            formattedPrice = price,
                            billingPeriodLabel = periodLabel,
                            formattedPriceWithPeriod = combinedPrice,
                            errorMessage = if (selectedOfferToken == null) {
                                "No active base plan offer found for \"$EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID\" in Google Play Console."
                            } else null
                        )
                    }
                } else {
                    selectedOfferToken = null
                    _uiState.update {
                        it.copy(
                            isLoadingProduct = false,
                            formattedPrice = null,
                            billingPeriodLabel = null,
                            formattedPriceWithPeriod = null,
                            errorMessage = "Subscription \"$EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID\" is not configured in Google Play Console for this build yet."
                        )
                    }
                }
            } else {
                Log.w(TAG, "Subscription product query failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
                _uiState.update {
                    it.copy(
                        isLoadingProduct = false,
                        errorMessage = friendlyBillingError(billingResult)
                    )
                }
            }
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        val details = extraShopProductDetails
        val offerToken = selectedOfferToken
        if (!billingClient.isReady) {
            _uiState.update {
                it.copy(errorMessage = "Connecting to Google Play Billing. Please try again in a moment.")
            }
            connectAndRefresh()
            return
        }
        if (details == null || offerToken.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Subscription \"$EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID\" is not available yet. Configure this subscription base plan in Google Play Console."
                )
            }
            queryExtraShopProduct()
            return
        }

        _uiState.update { it.copy(isPurchasing = true, errorMessage = null, statusMessage = null) }
        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()
        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        val result = billingClient.launchBillingFlow(activity, billingFlowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _uiState.update {
                it.copy(
                    isPurchasing = false,
                    errorMessage = friendlyBillingError(result)
                )
            }
        }
    }

    fun queryActiveSubscriptions() {
        if (!billingClient.isReady) return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                reconcileQueriedSubscriptions(purchases)
            } else {
                Log.w(TAG, "Subscription query failed (${billingResult.responseCode}): ${billingResult.debugMessage}")
            }
        }
    }

    private fun handleUpdatedPurchases(purchases: List<Purchase>) {
        val matching = purchases.filter { EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID in it.products }
        if (matching.isEmpty()) {
            _uiState.update { it.copy(isPurchasing = false) }
            return
        }

        val purchased = matching.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (purchased != null) {
            acknowledgeAndActivateSubscription(purchased, isNewPurchaseEvent = true)
            return
        }

        val hasPending = matching.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        if (hasPending) {
            _uiState.update {
                it.copy(
                    isPurchasing = false,
                    hasPendingPurchase = true,
                    statusMessage = "Subscription payment is pending confirmation from Google Play. Your 2nd shop slot will unlock automatically once confirmed."
                )
            }
        }
    }

    private fun reconcileQueriedSubscriptions(purchases: List<Purchase>) {
        val matching = purchases.filter { EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID in it.products }
        val activePurchase = matching.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (activePurchase != null) {
            acknowledgeAndActivateSubscription(activePurchase, isNewPurchaseEvent = false)
            return
        }

        val hasPending = matching.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        if (hasPending) {
            _uiState.update {
                it.copy(
                    isPurchasing = false,
                    hasPendingPurchase = true,
                    statusMessage = "Subscription payment is pending confirmation from Google Play. Your 2nd shop slot will unlock automatically once confirmed."
                )
            }
            return
        }

        // Confirmed BillingResponseCode.OK with no active subscription -> sync inactive/expired state
        syncSubscriptionInactive()
    }

    private fun acknowledgeAndActivateSubscription(purchase: Purchase, isNewPurchaseEvent: Boolean) {
        val token = purchase.purchaseToken
        if (token.isBlank() || !activeTokenSyncs.add("activate:$token")) return

        coroutineScope.launch {
            try {
                if (!purchase.isAcknowledged) {
                    val ackResult = acknowledgePurchaseSuspend(token)
                    if (ackResult.responseCode != BillingClient.BillingResponseCode.OK) {
                        Log.w(TAG, "Acknowledge failed (${ackResult.responseCode}): ${ackResult.debugMessage}")
                        _uiState.update {
                            it.copy(
                                isPurchasing = false,
                                errorMessage = friendlyBillingError(ackResult)
                            )
                        }
                        return@launch
                    }
                }

                val syncResult = withContext(Dispatchers.IO) {
                    onSubscriptionStateSynced(true, token)
                }
                syncResult.onSuccess { newMax ->
                    _uiState.update {
                        it.copy(
                            isPurchasing = false,
                            isSubscribed = true,
                            hasPendingPurchase = false,
                            errorMessage = null,
                            statusMessage = if (isNewPurchaseEvent) {
                                "2-Shop Pro active! You can now run up to $newMax active shops."
                            } else {
                                it.statusMessage
                            }
                        )
                    }
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isPurchasing = false,
                            errorMessage = error.localizedMessage ?: "Failed to activate subscription entitlement."
                        )
                    }
                }
            } finally {
                activeTokenSyncs.remove("activate:$token")
            }
        }
    }

    private fun syncSubscriptionInactive() {
        if (!activeTokenSyncs.add("deactivate")) return
        coroutineScope.launch {
            try {
                val syncResult = withContext(Dispatchers.IO) {
                    onSubscriptionStateSynced(false, null)
                }
                syncResult.onSuccess {
                    _uiState.update {
                        it.copy(
                            isPurchasing = false,
                            isSubscribed = false,
                            hasPendingPurchase = false
                        )
                    }
                }
            } finally {
                activeTokenSyncs.remove("deactivate")
            }
        }
    }

    private suspend fun acknowledgePurchaseSuspend(purchaseToken: String): BillingResult =
        suspendCancellableCoroutine { continuation ->
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchaseToken)
                .build()
            billingClient.acknowledgePurchase(ackParams) { result ->
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            }
        }

    fun clearFeedbackMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun endConnection() {
        if (billingClient.isReady) {
            billingClient.endConnection()
        }
    }

    private fun friendlyBillingError(result: BillingResult): String {
        return when (result.responseCode) {
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
                "Google Play Billing is unavailable on this device or emulator."
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR,
            BillingClient.BillingResponseCode.SERVICE_TIMEOUT ->
                "Unable to reach Google Play right now. Please check your connection and try again."
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
                "Subscription \"$EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID\" is not available yet. Publish it in Google Play Console first."
            else ->
                result.debugMessage.ifBlank { "Google Play Billing error (code ${result.responseCode})." }
        }
    }

    companion object {
        private const val TAG = "ShopBillingManager"
        const val EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID = "extra_shop_subscription"

        fun formatBillingPeriod(isoPeriod: String?): String? {
            val clean = isoPeriod?.trim()?.uppercase(Locale.US) ?: return null
            val match = Regex("""^P(\d+)([DWMY])$""").matchEntire(clean) ?: return null
            val count = match.groupValues[1].toIntOrNull() ?: return null
            val unit = match.groupValues[2]
            return when {
                count == 1 && unit == "D" -> "/day"
                count == 1 && unit == "W" -> "/week"
                count == 7 && unit == "D" -> "/week"
                count == 1 && unit == "M" -> "/month"
                count == 1 && unit == "Y" -> "/year"
                else -> {
                    val unitName = when (unit) {
                        "D" -> "days"
                        "W" -> "weeks"
                        "M" -> "months"
                        "Y" -> "years"
                        else -> return null
                    }
                    "/$count $unitName"
                }
            }
        }
    }
}
