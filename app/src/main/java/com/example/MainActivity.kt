package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ads.QueueAdManager
import com.example.billing.ShopBillingManager
import com.example.billing.ShopBillingUiState
import com.example.data.repository.QueueRepository
import com.example.notifications.TurnAlertNotifier
import com.example.ui.QueueViewModel
import com.example.ui.UserMode
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.components.NotificationBanner
import com.example.ui.components.QueueMeTopBar
import com.example.ui.components.RatingFeedbackDialog
import com.example.ui.customer.CustomerScreen
import com.example.ui.onboarding.RoleSelectionScreen
import com.example.ui.provider.ProviderScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.util.SpeechManager
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class MainActivity : ComponentActivity() {
    private val adManager = QueueAdManager()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        TurnAlertNotifier.ensureChannel(this)
        adManager.initialize(this)

        setContent {
            MyApplicationTheme {
                AppContent(adManager = adManager)
            }
        }
    }
}

@Composable
fun AppContent(adManager: QueueAdManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = user.uid
        key(uid) {
            val viewModel: QueueViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        QueueViewModel(
                            repository = QueueRepository(db, Firebase.auth),
                            currentUserId = uid,
                            speechManager = SpeechManager(app)
                        )
                    }
                }
            )

            val billingManager = remember(uid) {
                ShopBillingManager(
                    context = context.applicationContext,
                    coroutineScope = scope,
                    onSubscriptionStateSynced = { isSubscribed, token ->
                        viewModel.syncSubscriptionEntitlement(isSubscribed, token)
                    }
                )
            }
            val billingState by billingManager.uiState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current

            LaunchedEffect(billingManager) {
                billingManager.connectAndRefresh()
            }

            DisposableEffect(lifecycleOwner, billingManager) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        billingManager.refreshOnResume()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    billingManager.endConnection()
                }
            }

            AuthenticatedQueueMeApp(
                viewModel = viewModel,
                adManager = adManager,
                billingState = billingState,
                onPurchaseExtraShop = { activity -> billingManager.launchPurchaseFlow(activity) },
                onRefreshBillingProduct = { billingManager.queryExtraShopProduct() },
                userEmail = user.email,
                userDisplayName = user.displayName,
                onSignOut = {
                    signOut(credentialManager, scope) {
                        currentUser = null
                    }
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedQueueMeApp(
    viewModel: QueueViewModel,
    adManager: QueueAdManager,
    billingState: ShopBillingUiState,
    onPurchaseExtraShop: (Activity) -> Unit,
    onRefreshBillingProduct: () -> Unit,
    userEmail: String?,
    userDisplayName: String?,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val userMode by viewModel.userMode.collectAsStateWithLifecycle()
    val currentNotification by viewModel.currentNotification.collectAsStateWithLifecycle()
    val customerState by viewModel.customerState.collectAsStateWithLifecycle()

    var notificationsGranted by remember {
        mutableStateOf(TurnAlertNotifier.hasNotificationPermission(context))
    }
    var hasPromptedNotificationPermission by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted || TurnAlertNotifier.hasNotificationPermission(context)
    }

    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPromptedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            notificationsGranted = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsGranted = TurnAlertNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(customerState.activeTicket?.id, notificationsGranted) {
        if (customerState.activeTicket != null &&
            !notificationsGranted &&
            !hasPromptedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            requestNotificationPermission()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.turnAlertEvents.collect { event ->
            TurnAlertNotifier.notifyTurnStatus(
                context = context,
                ticketId = event.ticketId,
                shopName = event.shopName,
                formattedToken = event.formattedToken,
                milestone = event.milestone,
                peopleAhead = event.peopleAhead
            )
        }
    }

    val isAdsInitialized by adManager.isSdkInitialized.collectAsStateWithLifecycle()
    LaunchedEffect(userMode, isAdsInitialized) {
        if (userMode == UserMode.CUSTOMER && isAdsInitialized) {
            adManager.preloadInterstitial()
        }
    }

    LaunchedEffect(viewModel, adManager) {
        viewModel.postBookingAdEvents.collect {
            adManager.showInterstitialIfReady(context.findActivity())
        }
    }

    if (userMode == null) {
        RoleSelectionScreen(
            onSelectRole = { selectedRole ->
                viewModel.setUserMode(selectedRole)
            },
            userEmail = userEmail,
            onSignOut = onSignOut
        )
    } else {
        when (userMode) {
            UserMode.SHOP_OWNER -> {
                BackHandler {
                    viewModel.setUserMode(UserMode.CUSTOMER)
                }
            }
            UserMode.CUSTOMER -> {
                if (customerState.lookupShop != null) {
                    BackHandler {
                        viewModel.clearCustomerSearch()
                    }
                } else {
                    BackHandler {
                        viewModel.resetToRoleSelection()
                    }
                }
            }
            null -> {}
        }

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("main_scaffold"),
            contentWindowInsets = WindowInsets.navigationBars,
            topBar = {
                QueueMeTopBar(
                    currentMode = userMode!!,
                    onModeChange = { viewModel.setUserMode(it) },
                    onTestAudio = {
                        viewModel.speechManager.announceDone("Q-042", userDisplayName ?: "Alex")
                    },
                    onOpenRoleSelector = {
                        viewModel.resetToRoleSelection()
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (userMode) {
                    UserMode.CUSTOMER -> {
                        CustomerScreen(
                            viewModel = viewModel,
                            adManager = adManager,
                            notificationsGranted = notificationsGranted,
                            onRequestNotificationPermission = requestNotificationPermission,
                            defaultCustomerName = userDisplayName.orEmpty(),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    UserMode.SHOP_OWNER -> {
                        ProviderScreen(
                            viewModel = viewModel,
                            billingState = billingState,
                            onPurchaseExtraShop = onPurchaseExtraShop,
                            onRefreshBillingProduct = onRefreshBillingProduct,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    null -> {}
                }

                NotificationBanner(
                    notification = currentNotification,
                    onDismiss = { viewModel.dismissNotification() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                )

                if (customerState.showRatingDialog) {
                    RatingFeedbackDialog(
                        ticket = customerState.completedTicketForFeedback,
                        onDismiss = { viewModel.dismissRatingDialog() },
                        onSubmit = { rating, comment ->
                            viewModel.submitFeedback(rating, comment)
                        }
                    )
                }
            }
        }
    }
}
