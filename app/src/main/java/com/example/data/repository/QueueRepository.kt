package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.*
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.util.ShopCodeAllocator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

class ShopLimitReachedException(
    val usedShops: Int,
    val maxShopsAllowed: Int
) : IllegalStateException(
    "You have reached your limit of $maxShopsAllowed active shop${if (maxShopsAllowed == 1) "" else "s"}. Subscribe to 2-Shop Pro to run a 2nd shop."
)

data class SubscriptionSyncResult(
    val maxShopsAllowed: Int,
    val subscriptionActive: Boolean,
    val pausedExtraShopsCount: Int = 0
)

class ShopCodeAlreadyTakenException(
    val code: String
) : IllegalStateException(
    "Shop code $code is already in use. Enter another 4–6 digit code or leave blank to auto-assign."
)

private class CodeCollisionException(val code: String) : IllegalStateException()

class QueueRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    // Convenience constructor resolving the provisioned named Firestore database
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private inline fun <T> Flow<T>.logAndRethrowFirestoreError(
        operationType: OperationType,
        path: String,
        expectedUid: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    // --- Real-Time Streams ---

    fun observeUserSession(userId: String): Flow<UserSessionEntity?> = flow {
        val uid = requireUserId()
        check(uid == userId && userId.isNotBlank()) { "Session user mismatch." }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserSessionEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrowFirestoreError(OperationType.GET, path, uid)
        )
    }

    fun observeOpenShops(): Flow<List<ShopEntity>> = flow {
        val uid = requireUserId()
        val path = "shops"
        emitAll(
            db.collection("shops")
                .whereEqualTo("acceptingQueue", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeOwnedShops(ownerId: String): Flow<List<ShopEntity>> = flow {
        val uid = requireUserId()
        check(uid == ownerId && ownerId.isNotBlank()) { "Owner ID mismatch." }
        val path = "shops"
        emitAll(
            db.collection("shops")
                .whereEqualTo("ownerId", ownerId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedWith(
                            compareBy<ShopEntity> { it.createdAt?.seconds ?: Long.MAX_VALUE }
                                .thenBy { it.createdAt?.nanoseconds ?: Int.MAX_VALUE }
                                .thenBy { it.id }
                        )
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeShop(shopId: String): Flow<ShopEntity?> = flow {
        val uid = requireUserId()
        require(shopId.isNotBlank()) { "Shop ID must not be blank." }
        val path = "shops/$shopId"
        emitAll(
            db.collection("shops").document(shopId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrowFirestoreError(OperationType.GET, path, uid)
        )
    }

    fun observeServicesByShop(shopId: String, asOwner: Boolean): Flow<List<ServiceEntity>> = flow {
        val uid = requireUserId()
        require(shopId.isNotBlank()) { "Shop ID must not be blank." }
        val path = "shops/$shopId/services"
        val query = if (asOwner) {
            db.collection("shops").document(shopId).collection("services")
                .whereEqualTo("shopOwnerId", uid)
        } else {
            db.collection("shops").document(shopId).collection("services")
                .whereEqualTo("shopAcceptingQueue", true)
        }
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ServiceEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeTicketsForOwner(shopId: String, ownerId: String): Flow<List<QueueTicketEntity>> = flow {
        val uid = requireUserId()
        check(uid == ownerId) { "Owner ID mismatch." }
        require(shopId.isNotBlank()) { "Shop ID must not be blank." }
        val path = "shops/$shopId/tickets"
        emitAll(
            db.collection("shops").document(shopId).collection("tickets")
                .whereEqualTo("shopOwnerId", ownerId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(QueueTicketEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.ticketNumber }
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeTicket(shopId: String, ticketId: String): Flow<QueueTicketEntity?> = flow {
        val uid = requireUserId()
        require(shopId.isNotBlank() && ticketId.isNotBlank()) { "Shop/Ticket ID must not be blank." }
        val path = "shops/$shopId/tickets/$ticketId"
        emitAll(
            db.collection("shops").document(shopId).collection("tickets").document(ticketId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(QueueTicketEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .logAndRethrowFirestoreError(OperationType.GET, path, uid)
        )
    }

    fun observeFeedbacksForOwner(shopId: String, ownerId: String): Flow<List<FeedbackEntity>> = flow {
        val uid = requireUserId()
        check(uid == ownerId) { "Owner ID mismatch." }
        require(shopId.isNotBlank()) { "Shop ID must not be blank." }
        val path = "shops/$shopId/feedbacks"
        emitAll(
            db.collection("shops").document(shopId).collection("feedbacks")
                .whereEqualTo("shopOwnerId", ownerId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(FeedbackEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeCustomerHistory(userId: String): Flow<List<TicketHistoryEntity>> = flow {
        val uid = requireUserId()
        check(uid == userId && userId.isNotBlank()) { "History user mismatch." }
        val path = "users/$userId/history"
        emitAll(
            db.collection("users").document(userId).collection("history")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(TicketHistoryEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.joinedAt?.seconds ?: it.updatedAt?.seconds ?: 0L }
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    fun observeWallet(userId: String): Flow<WalletEntity> = flow {
        val uid = requireUserId()
        check(uid == userId && userId.isNotBlank()) { "Wallet user mismatch." }
        val path = "wallets/$userId"
        emitAll(
            db.collection("wallets").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(WalletEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: WalletEntity(userId = userId)
                    } else {
                        WalletEntity(userId = userId)
                    }
                }
                .logAndRethrowFirestoreError(OperationType.GET, path, uid)
        )
    }

    fun observeWalletTransactions(userId: String): Flow<List<WalletTransactionEntity>> = flow {
        val uid = requireUserId()
        check(uid == userId && userId.isNotBlank()) { "Wallet transactions user mismatch." }
        val path = "wallets/$userId/transactions"
        emitAll(
            db.collection("wallets").document(userId).collection("transactions")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(WalletTransactionEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: Long.MAX_VALUE }
                        .take(50)
                }
                .logAndRethrowFirestoreError(OperationType.LIST, path, uid)
        )
    }

    // --- One-Shot Lookup ---

    suspend fun findShopById(shopId: String): Result<ShopEntity?> {
        val cleanId = shopId.trim()
        if (cleanId.isBlank()) return Result.success(null)
        val path = "shops/$cleanId"
        return try {
            requireUserId()
            val snap = db.collection("shops").document(cleanId).get().await()
            val shop = snap.toObject(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            Result.success(shop)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                // Shop exists with acceptingQueue == false for non-owner
                return Result.success(null)
            }
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun findShopByShortCode(code: String): Result<ShopEntity?> {
        val path = "shops"
        return try {
            requireUserId()
            val cleanCode = code.trim()
            if (!ShopCodeAllocator.isValidCode(cleanCode)) {
                return Result.success(null)
            }

            // Fast O(1) lookup via /shopCodes/{code} reservation index
            val codeSnap = db.collection("shopCodes").document(cleanCode).get().await()
            val reservedShopId = codeSnap.getString("shopId").orEmpty().trim()
            if (codeSnap.exists() && reservedShopId.isNotBlank()) {
                val directMatch = findShopById(reservedShopId).getOrNull()
                if (directMatch != null && (directMatch.acceptingQueue || directMatch.ownerId == auth.currentUser?.uid)) {
                    return Result.success(directMatch)
                }
            }

            // Fallback for legacy shops created before /shopCodes reservation index
            val snapshot = db.collection("shops")
                .whereEqualTo("acceptingQueue", true)
                .get()
                .await()
            val match = snapshot.toObjects(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .firstOrNull { it.shortCode == cleanCode }
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    private suspend fun isCodeAvailable(code: String, uid: String): Boolean {
        val codeSnap = db.collection("shopCodes").document(code).get().await()
        if (codeSnap.exists()) return false

        val activeLegacySnap = db.collection("shops")
            .whereEqualTo("acceptingQueue", true)
            .whereEqualTo("shortCode", code)
            .limit(1)
            .get()
            .await()
        if (!activeLegacySnap.isEmpty) return false

        val ownedLegacySnap = db.collection("shops")
            .whereEqualTo("ownerId", uid)
            .whereEqualTo("shortCode", code)
            .limit(1)
            .get()
            .await()
        return ownedLegacySnap.isEmpty
    }

    private suspend fun allocateAvailableCode(
        uid: String,
        knownUsedCodes: Set<String>
    ): String {
        val excluded = knownUsedCodes.toMutableSet()
        for (tier in ShopCodeAllocator.TIERS) {
            if (ShopCodeAllocator.isTierSaturated(tier, excluded)) continue
            repeat(12) {
                var candidate: String? = null
                repeat(20) {
                    val pick = Random.nextInt(tier.range.first, tier.range.last + 1).toString()
                    if (pick !in excluded) {
                        candidate = pick
                        return@repeat
                    }
                }
                val chosen = candidate ?: return@repeat
                excluded.add(chosen)
                if (isCodeAvailable(chosen, uid)) {
                    return chosen
                }
            }
        }
        return ShopCodeAllocator.nextCandidate(excluded, minDigits = ShopCodeAllocator.MAX_DIGITS)
            ?: throw IllegalStateException("No available shop codes remain.")
    }

    // --- Mutations ---

    suspend fun createShop(
        name: String,
        category: String,
        description: String,
        shortCode: String = "",
        avgWaitPerPerson: Int,
        workingDays: List<String> = DEFAULT_WORKING_DAYS,
        openTime: String = DEFAULT_OPEN_TIME,
        closeTime: String = DEFAULT_CLOSE_TIME,
        knownUsedCodes: Set<String> = emptySet()
    ): Result<ShopEntity> {
        var docPath = "shops"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim().take(80)
            val cleanCategory = category.trim().ifBlank { "Retail & Services" }.take(60)
            val cleanDesc = description.trim().take(300)
            val requestedDigits = ShopCodeAllocator.normalizeDigits(shortCode)
            val isCustomCodeRequested = requestedDigits.isNotBlank()
            if (isCustomCodeRequested) {
                require(ShopCodeAllocator.isValidCode(requestedDigits)) {
                    "Shop code must be 4 to 6 digits."
                }
            }
            val safeAvgWait = avgWaitPerPerson.coerceIn(1, 240)
            val cleanDays = ALL_WEEKDAYS.filter { day -> day in workingDays.map(String::uppercase) }
            val cleanOpen = openTime.trim().ifBlank { DEFAULT_OPEN_TIME }.take(24)
            val cleanClose = closeTime.trim().ifBlank { DEFAULT_CLOSE_TIME }.take(24)
            require(cleanName.isNotBlank()) { "Shop name cannot be blank." }

            val userRef = db.collection("users").document(uid)
            val userSnap = userRef.get().await()
            val userSubActive = userSnap.getBoolean("subscriptionActive") ?: false
            val rawMaxShops = (userSnap.getLong("maxShopsAllowed")?.toInt() ?: FREE_MAX_SHOPS)
            val initialMaxShops = if (userSubActive) {
                rawMaxShops.coerceIn(FREE_MAX_SHOPS, SUBSCRIBED_MAX_SHOPS)
            } else {
                FREE_MAX_SHOPS
            }
            val ownedShopCount = db.collection("shops")
                .whereEqualTo("ownerId", uid)
                .get()
                .await()
                .size()
            if (ownedShopCount >= initialMaxShops) {
                throw ShopLimitReachedException(ownedShopCount, initialMaxShops)
            }

            if (isCustomCodeRequested && !isCodeAvailable(requestedDigits, uid)) {
                throw ShopCodeAlreadyTakenException(requestedDigits)
            }

            val attemptedCodes = knownUsedCodes.toMutableSet()
            val maxTransactionAttempts = if (isCustomCodeRequested) 1 else 5
            var createdShop: ShopEntity? = null

            for (attempt in 1..maxTransactionAttempts) {
                val chosenCode = if (isCustomCodeRequested) {
                    requestedDigits
                } else {
                    allocateAvailableCode(uid, attemptedCodes)
                }
                attemptedCodes.add(chosenCode)

                val shopRef = db.collection("shops").document()
                val codeRef = db.collection("shopCodes").document(chosenCode)
                docPath = shopRef.path

                try {
                    db.runTransaction { tx ->
                        val latestUserSnap = tx.get(userRef)
                        val latestSubActive = latestUserSnap.getBoolean("subscriptionActive") ?: false
                        val latestRawMax = (latestUserSnap.getLong("maxShopsAllowed")?.toInt() ?: FREE_MAX_SHOPS)
                        val latestMax = if (latestSubActive) {
                            latestRawMax.coerceIn(FREE_MAX_SHOPS, SUBSCRIBED_MAX_SHOPS)
                        } else {
                            FREE_MAX_SHOPS
                        }
                        if (ownedShopCount >= latestMax) {
                            throw ShopLimitReachedException(ownedShopCount, latestMax)
                        }
                        val existingCodeSnap = tx.get(codeRef)
                        if (existingCodeSnap.exists()) {
                            throw CodeCollisionException(chosenCode)
                        }

                        val shopPayload = mapOf(
                            "ownerId" to uid,
                            "name" to cleanName,
                            "category" to cleanCategory,
                            "description" to cleanDesc,
                            "shortCode" to chosenCode,
                            "averageWaitMinutesPerPerson" to safeAvgWait,
                            "acceptingQueue" to true,
                            "workingDays" to cleanDays,
                            "openTime" to cleanOpen,
                            "closeTime" to cleanClose,
                            "nextTicketNumber" to 0,
                            "currentServingNumber" to 0,
                            "activeWaitingCount" to 0,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        val codePayload = mapOf(
                            "code" to chosenCode,
                            "shopId" to shopRef.id,
                            "ownerId" to uid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        tx.set(shopRef, shopPayload)
                        tx.set(codeRef, codePayload)
                    }.await()

                    createdShop = ShopEntity(
                        id = shopRef.id,
                        ownerId = uid,
                        name = cleanName,
                        category = cleanCategory,
                        description = cleanDesc,
                        shortCode = chosenCode,
                        averageWaitMinutesPerPerson = safeAvgWait,
                        acceptingQueue = true,
                        workingDays = cleanDays,
                        openTime = cleanOpen,
                        closeTime = cleanClose,
                        nextTicketNumber = 0,
                        currentServingNumber = 0,
                        activeWaitingCount = 0
                    )
                    break
                } catch (collision: CodeCollisionException) {
                    if (isCustomCodeRequested || attempt == maxTransactionAttempts) {
                        throw ShopCodeAlreadyTakenException(collision.code)
                    }
                }
            }

            Result.success(
                createdShop ?: throw IllegalStateException("Could not allocate unique shop code.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createSampleBarbershopForOwner(knownUsedCodes: Set<String> = emptySet()): Result<ShopEntity> {
        return try {
            val shopResult = createShop(
                name = "Blade & Co. Barbershop",
                category = "Salon & Grooming",
                description = "Premium men's grooming, fade haircuts, and hot towel beard styling.",
                shortCode = "",
                avgWaitPerPerson = 15,
                workingDays = DEFAULT_WORKING_DAYS,
                openTime = DEFAULT_OPEN_TIME,
                closeTime = DEFAULT_CLOSE_TIME,
                knownUsedCodes = knownUsedCodes
            )
            val shop = shopResult.getOrThrow()
            addService(shop.id, "Classic Haircut & Wash", 25, 28.0, "Precision scissor & clipper cut with wash.", shop.acceptingQueue)
            addService(shop.id, "Beard Sculpting & Trim", 15, 18.0, "Crisp razor line-up with aromatic beard balm.", shop.acceptingQueue)
            addService(shop.id, "Full Royal Service", 40, 42.0, "Haircut, hot towel shave, facial massage.", shop.acceptingQueue)
            Result.success(shop)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun addService(
        shopId: String,
        name: String,
        durationMinutes: Int,
        price: Double,
        description: String,
        shopAcceptingQueue: Boolean = true,
        unit: ServiceUnit = ServiceUnit.ITEM
    ): Result<ServiceEntity> {
        var docPath = "shops/$shopId/services"
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank()) { "Shop ID must not be blank." }
            val cleanName = name.trim().take(80)
            require(cleanName.isNotBlank()) { "Service name cannot be blank." }
            val safeDuration = durationMinutes.coerceIn(1, 480)
            val safePrice = price.coerceIn(0.0, 100000.0)
            val cleanDesc = description.trim().take(300)

            val serviceRef = db.collection("shops").document(shopId).collection("services").document()
            docPath = serviceRef.path
            val payload = mapOf(
                "shopId" to shopId,
                "shopOwnerId" to uid,
                "shopAcceptingQueue" to shopAcceptingQueue,
                "name" to cleanName,
                "durationMinutes" to safeDuration,
                "price" to safePrice,
                "unit" to unit.name,
                "description" to cleanDesc,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            serviceRef.set(payload).await()

            Result.success(
                ServiceEntity(
                    id = serviceRef.id,
                    shopId = shopId,
                    shopOwnerId = uid,
                    shopAcceptingQueue = shopAcceptingQueue,
                    name = cleanName,
                    durationMinutes = safeDuration,
                    price = safePrice,
                    unit = unit.name,
                    description = cleanDesc
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteService(shopId: String, serviceId: String): Result<Unit> {
        val docPath = "shops/$shopId/services/$serviceId"
        return try {
            requireUserId()
            require(shopId.isNotBlank() && serviceId.isNotBlank()) { "Shop ID and Service ID must not be blank." }
            db.collection("shops")
                .document(shopId)
                .collection("services")
                .document(serviceId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun ensureShopCanOpenWithSubscription(uid: String, shopId: String) {
        val userSnap = db.collection("users").document(uid).get().await()
        val subActive = userSnap.getBoolean("subscriptionActive") ?: false
        val rawMax = (userSnap.getLong("maxShopsAllowed")?.toInt() ?: FREE_MAX_SHOPS)
        val allowedMax = if (subActive) {
            rawMax.coerceIn(FREE_MAX_SHOPS, SUBSCRIBED_MAX_SHOPS)
        } else {
            FREE_MAX_SHOPS
        }
        val ownedSnap = db.collection("shops")
            .whereEqualTo("ownerId", uid)
            .get()
            .await()
        val orderedShops = ownedSnap.toObjects(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            .sortedWith(
                compareBy<ShopEntity> { it.createdAt?.seconds ?: Long.MAX_VALUE }
                    .thenBy { it.createdAt?.nanoseconds ?: Int.MAX_VALUE }
                    .thenBy { it.id }
            )
        if (orderedShops.size > allowedMax && !canActivateShopWithQuota(shopId, orderedShops, allowedMax)) {
            throw ShopLimitReachedException(orderedShops.size, allowedMax)
        }
    }

    suspend fun updateShopScheduleAndStatus(
        shopId: String,
        workingDays: List<String>,
        openTime: String,
        closeTime: String,
        acceptingQueue: Boolean
    ): Result<Unit> {
        val shopRef = db.collection("shops").document(shopId)
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank()) { "Shop ID must not be blank." }
            if (acceptingQueue) {
                ensureShopCanOpenWithSubscription(uid, shopId)
            }
            val cleanDays = ALL_WEEKDAYS.filter { day -> day in workingDays.map(String::uppercase) }
            val cleanOpen = openTime.trim().ifBlank { DEFAULT_OPEN_TIME }.take(24)
            val cleanClose = closeTime.trim().ifBlank { DEFAULT_CLOSE_TIME }.take(24)

            val serviceDocs = shopRef.collection("services")
                .whereEqualTo("shopOwnerId", uid)
                .get()
                .await()
                .documents

            val shopUpdates = mapOf(
                "workingDays" to cleanDays,
                "openTime" to cleanOpen,
                "closeTime" to cleanClose,
                "acceptingQueue" to acceptingQueue,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val chunks = serviceDocs.chunked(400)
            if (chunks.isEmpty()) {
                shopRef.update(shopUpdates).await()
            } else {
                chunks.forEachIndexed { index, docs ->
                    val batch = db.batch()
                    if (index == 0) {
                        batch.update(shopRef, shopUpdates)
                    }
                    docs.forEach { doc ->
                        batch.update(
                            doc.reference,
                            mapOf(
                                "shopAcceptingQueue" to acceptingQueue,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, shopRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateShopAcceptingQueue(
        shopId: String,
        acceptingQueue: Boolean
    ): Result<Unit> {
        val shopRef = db.collection("shops").document(shopId)
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank()) { "Shop ID must not be blank." }
            if (acceptingQueue) {
                ensureShopCanOpenWithSubscription(uid, shopId)
            }

            val serviceDocs = shopRef.collection("services")
                .whereEqualTo("shopOwnerId", uid)
                .get()
                .await()
                .documents

            val shopUpdates = mapOf(
                "acceptingQueue" to acceptingQueue,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val chunks = serviceDocs.chunked(400)
            if (chunks.isEmpty()) {
                shopRef.update(shopUpdates).await()
            } else {
                chunks.forEachIndexed { index, docs ->
                    val batch = db.batch()
                    if (index == 0) {
                        batch.update(shopRef, shopUpdates)
                    }
                    docs.forEach { doc ->
                        batch.update(
                            doc.reference,
                            mapOf(
                                "shopAcceptingQueue" to acceptingQueue,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, shopRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateShopCoinDiscountSettings(
        shopId: String,
        acceptsCoinDiscount: Boolean,
        maxCoinDiscountPercent: Int
    ): Result<Unit> {
        val shopRef = db.collection("shops").document(shopId)
        return try {
            requireUserId()
            require(shopId.isNotBlank()) { "Shop ID must not be blank." }
            val safeMaxPercent = maxCoinDiscountPercent.coerceIn(5, 50)
            shopRef.update(
                mapOf(
                    "acceptsCoinDiscount" to acceptsCoinDiscount,
                    "maxCoinDiscountPercent" to safeMaxPercent,
                    "coinsPerCurrencyUnit" to COINS_PER_CURRENCY_UNIT,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, shopRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteShop(shopId: String): Result<Unit> {
        val shopRef = db.collection("shops").document(shopId)
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank()) { "Shop ID must not be blank." }

            val shopSnap = shopRef.get().await()
            val shopShortCode = shopSnap.getString("shortCode").orEmpty().trim()

            val servicesSnap = shopRef.collection("services")
                .whereEqualTo("shopOwnerId", uid)
                .get()
                .await()
            val ticketsSnap = shopRef.collection("tickets")
                .whereEqualTo("shopOwnerId", uid)
                .get()
                .await()
            val feedbacksSnap = shopRef.collection("feedbacks")
                .whereEqualTo("shopOwnerId", uid)
                .get()
                .await()

            val childRefs = buildList {
                servicesSnap.documents.forEach { add(it.reference) }
                ticketsSnap.documents.forEach { add(it.reference) }
                feedbacksSnap.documents.forEach { add(it.reference) }
            }

            for (chunk in childRefs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it) }
                batch.commit().await()
            }

            shopRef.delete().await()

            if (ShopCodeAllocator.isValidCode(shopShortCode)) {
                val codeRef = db.collection("shopCodes").document(shopShortCode)
                val codeSnap = codeRef.get().await()
                if (codeSnap.exists() && codeSnap.getString("ownerId") == uid) {
                    codeRef.delete().await()
                }
            }

            val userRef = db.collection("users").document(uid)
            val userSnap = userRef.get().await()
            if (userSnap.exists() && userSnap.getString("activeShopId") == shopId) {
                userRef.update(
                    mapOf(
                        "activeShopId" to "",
                        "activeTicketId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, shopRef.path)
            Result.failure(e)
        }
    }

    suspend fun syncSubscriptionEntitlement(
        isSubscribed: Boolean,
        purchaseToken: String? = null
    ): Result<SubscriptionSyncResult> {
        var docPath = "users"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path

            if (isSubscribed) {
                val cleanToken = purchaseToken?.trim()?.take(512).orEmpty()
                require(cleanToken.length >= 8) { "Invalid subscription purchase token." }

                db.runTransaction { tx ->
                    val snap = tx.get(userRef)
                    if (snap.exists()) {
                        val existingTokens = (snap.get("redeemedPurchaseTokens") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?: emptyList()
                        val alreadySub = snap.getBoolean("subscriptionActive") == true
                        val currentMax = snap.getLong("maxShopsAllowed")?.toInt() ?: FREE_MAX_SHOPS
                        if (alreadySub && currentMax == SUBSCRIBED_MAX_SHOPS && cleanToken in existingTokens) {
                            return@runTransaction
                        }
                        val updatedTokens = when {
                            cleanToken in existingTokens -> existingTokens
                            existingTokens.size < 50 -> existingTokens + cleanToken
                            else -> existingTokens
                        }
                        tx.update(
                            userRef,
                            mapOf(
                                "maxShopsAllowed" to SUBSCRIBED_MAX_SHOPS,
                                "subscriptionActive" to true,
                                "redeemedPurchaseTokens" to updatedTokens,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        tx.set(
                            userRef,
                            mapOf(
                                "userId" to uid,
                                "activeShopId" to "",
                                "activeTicketId" to "",
                                "maxShopsAllowed" to SUBSCRIBED_MAX_SHOPS,
                                "subscriptionActive" to true,
                                "redeemedPurchaseTokens" to listOf(cleanToken),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }.await()

                Result.success(
                    SubscriptionSyncResult(
                        maxShopsAllowed = SUBSCRIBED_MAX_SHOPS,
                        subscriptionActive = true,
                        pausedExtraShopsCount = 0
                    )
                )
            } else {
                db.runTransaction { tx ->
                    val snap = tx.get(userRef)
                    if (snap.exists()) {
                        val wasSub = snap.getBoolean("subscriptionActive") == true
                        val currentMax = snap.getLong("maxShopsAllowed")?.toInt() ?: FREE_MAX_SHOPS
                        if (wasSub || currentMax != FREE_MAX_SHOPS) {
                            tx.update(
                                userRef,
                                mapOf(
                                    "maxShopsAllowed" to FREE_MAX_SHOPS,
                                    "subscriptionActive" to false,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                }.await()

                val pausedCount = pauseExtraShopsBeyondLimit(FREE_MAX_SHOPS).getOrDefault(0)
                Result.success(
                    SubscriptionSyncResult(
                        maxShopsAllowed = FREE_MAX_SHOPS,
                        subscriptionActive = false,
                        pausedExtraShopsCount = pausedCount
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun pauseExtraShopsBeyondLimit(maxActiveShops: Int = FREE_MAX_SHOPS): Result<Int> {
        var docPath = "shops"
        return try {
            val uid = requireUserId()
            val safeLimit = maxActiveShops.coerceAtLeast(FREE_MAX_SHOPS)
            val ownedSnap = db.collection("shops")
                .whereEqualTo("ownerId", uid)
                .get()
                .await()
            val orderedShops = ownedSnap.toObjects(ShopEntity::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedWith(
                    compareBy<ShopEntity> { it.createdAt?.seconds ?: Long.MAX_VALUE }
                        .thenBy { it.createdAt?.nanoseconds ?: Int.MAX_VALUE }
                        .thenBy { it.id }
                )

            val extraActiveShops = orderedShops.drop(safeLimit).filter { it.acceptingQueue }
            var pausedCount = 0
            for (shop in extraActiveShops) {
                docPath = "shops/${shop.id}"
                if (updateShopAcceptingQueue(shop.id, acceptingQueue = false).isSuccess) {
                    pausedCount++
                }
            }
            Result.success(pausedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinQueue(
        shopId: String,
        customerName: String,
        customerPhone: String,
        serviceId: String?,
        serviceName: String,
        serviceDurationMinutes: Int,
        customerNote: String = "",
        totalQuantity: Double = 1.0,
        totalPrice: Double = 0.0,
        useCoins: Boolean = false
    ): Result<QueueTicketEntity> {
        val shopRef = db.collection("shops").document(shopId)
        val ticketRef = shopRef.collection("tickets").document()
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank()) { "Shop ID cannot be blank." }
            val cleanCustomerName = customerName.trim().take(60)
            require(cleanCustomerName.isNotBlank()) { "Customer name is required." }
            val cleanPhone = customerPhone.trim().take(30)
            val cleanServiceName = serviceName.trim().ifBlank { "General Walk-in" }.take(300)
            val cleanServiceId = serviceId?.takeIf { it.isNotBlank() }?.take(128)
            val cleanNote = customerNote.trim().take(250)
            val safeQuantity = roundQuantity(totalQuantity).coerceIn(0.01, 999.0)
            val safePrice = totalPrice.coerceIn(0.0, 1000000.0)
            val userRef = db.collection("users").document(uid)
            val historyRef = userRef.collection("history").document(ticketRef.id)
            val walletRef = db.collection("wallets").document(uid)

            val createdTicket = db.runTransaction { tx ->
                val shopSnap = tx.get(shopRef)
                if (!shopSnap.exists()) {
                    throw IllegalStateException("Shop not found.")
                }
                val shopEntity = shopSnap.toObject(
                    ShopEntity::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: throw IllegalStateException("Shop not found.")

                if (!shopEntity.acceptingQueue) {
                    throw IllegalStateException("This shop is not currently accepting queue entries.")
                }
                if (!shopEntity.isWithinWorkingHours()) {
                    throw IllegalStateException(
                        "This shop is currently closed (${shopEntity.formattedWorkingHours}). Booking is unavailable outside working hours."
                    )
                }
                val userSnap = tx.get(userRef)
                val walletSnap = if (useCoins) tx.get(walletRef) else null

                val availableCoins = walletSnap?.takeIf { it.exists() }
                    ?.getLong("coinBalance")
                    ?.coerceAtLeast(0L)
                    ?: 0L
                val discountQuote = if (useCoins) {
                    computeCoinDiscount(
                        subtotal = safePrice,
                        coinBalance = availableCoins,
                        acceptsCoinDiscount = shopEntity.acceptsCoinDiscount,
                        maxDiscountPercent = shopEntity.effectiveMaxCoinDiscountPercent,
                        coinsPerCurrencyUnit = shopEntity.effectiveCoinsPerCurrencyUnit
                    )
                } else {
                    CoinDiscountQuote(coinsUsed = 0L, discountAmount = 0.0, finalPrice = safePrice)
                }

                val shopOwnerId = shopEntity.ownerId
                val shopDisplayName = shopEntity.name.trim().ifBlank { "QueueMe Shop" }.take(80)
                val nextTicketNumber = shopEntity.nextTicketNumber + 1
                val currentServing = shopEntity.currentServingNumber
                val activeWaiting = shopEntity.activeWaitingCount
                val avgWait = shopEntity.averageWaitMinutesPerPerson
                val peopleAhead = (nextTicketNumber - currentServing - 1).coerceAtLeast(0)
                val calculatedWait = (peopleAhead * avgWait).coerceAtLeast(serviceDurationMinutes).coerceIn(0, 1440)

                val rawTicketPayload = mapOf(
                    "shopId" to shopId,
                    "shopOwnerId" to shopOwnerId,
                    "customerUid" to uid,
                    "serviceId" to cleanServiceId,
                    "serviceName" to cleanServiceName,
                    "customerName" to cleanCustomerName,
                    "customerPhone" to cleanPhone,
                    "customerNote" to cleanNote,
                    "totalQuantity" to safeQuantity,
                    "totalPrice" to discountQuote.finalPrice,
                    "originalPrice" to safePrice,
                    "discountAmount" to discountQuote.discountAmount,
                    "coinsRedeemed" to discountQuote.coinsUsed,
                    "paymentStatus" to PaymentStatus.UNPAID.name,
                    "paymentMethod" to PaymentMethod.NONE.name,
                    "ticketNumber" to nextTicketNumber,
                    "status" to TicketStatus.WAITING.name,
                    "estimatedWaitMinutes" to calculatedWait,
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null } as Map<String, Any>

                val historyPayload = mapOf(
                    "userId" to uid,
                    "shopId" to shopId,
                    "shopName" to shopDisplayName,
                    "shopShortCode" to shopEntity.shortCode.trim().take(10),
                    "ticketId" to ticketRef.id,
                    "ticketNumber" to nextTicketNumber,
                    "customerName" to cleanCustomerName,
                    "serviceName" to cleanServiceName,
                    "customerNote" to cleanNote,
                    "totalQuantity" to safeQuantity,
                    "totalPrice" to discountQuote.finalPrice,
                    "originalPrice" to safePrice,
                    "discountAmount" to discountQuote.discountAmount,
                    "coinsRedeemed" to discountQuote.coinsUsed,
                    "status" to TicketStatus.WAITING.name,
                    "paymentStatus" to PaymentStatus.UNPAID.name,
                    "paymentMethod" to PaymentMethod.NONE.name,
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )

                tx.set(ticketRef, rawTicketPayload)
                tx.update(
                    shopRef,
                    mapOf(
                        "nextTicketNumber" to nextTicketNumber,
                        "activeWaitingCount" to (activeWaiting + 1),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                if (userSnap.exists()) {
                    tx.update(
                        userRef,
                        mapOf(
                            "activeShopId" to shopId,
                            "activeTicketId" to ticketRef.id,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.set(
                        userRef,
                        mapOf(
                            "userId" to uid,
                            "activeShopId" to shopId,
                            "activeTicketId" to ticketRef.id,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                tx.set(historyRef, historyPayload)

                if (discountQuote.coinsUsed > 0L && walletSnap != null && walletSnap.exists()) {
                    val currentBalance = walletSnap.getLong("coinBalance")?.coerceAtLeast(0L) ?: 0L
                    val currentRedeemed = walletSnap.getLong("lifetimeRedeemed")?.coerceAtLeast(0L) ?: 0L
                    val actualUsed = minOf(discountQuote.coinsUsed, currentBalance)
                    if (actualUsed > 0L) {
                        tx.update(
                            walletRef,
                            mapOf(
                                "coinBalance" to (currentBalance - actualUsed),
                                "lifetimeRedeemed" to (currentRedeemed + actualUsed),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        val walletTxRef = walletRef.collection("transactions").document(ticketRef.id)
                        tx.set(
                            walletTxRef,
                            mapOf(
                                "userId" to uid,
                                "type" to WalletTransactionType.REDEEM.name,
                                "amount" to actualUsed,
                                "sourceApp" to "QueueMe",
                                "shopId" to shopId,
                                "shopName" to shopDisplayName,
                                "ticketId" to ticketRef.id,
                                "note" to "Discount on $cleanServiceName".take(200),
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }

                QueueTicketEntity(
                    id = ticketRef.id,
                    shopId = shopId,
                    shopOwnerId = shopOwnerId,
                    customerUid = uid,
                    serviceId = cleanServiceId,
                    serviceName = cleanServiceName,
                    customerName = cleanCustomerName,
                    customerPhone = cleanPhone,
                    customerNote = cleanNote,
                    totalQuantity = safeQuantity,
                    totalPrice = discountQuote.finalPrice,
                    originalPrice = safePrice,
                    discountAmount = discountQuote.discountAmount,
                    coinsRedeemed = discountQuote.coinsUsed,
                    paymentStatus = PaymentStatus.UNPAID.name,
                    paymentMethod = PaymentMethod.NONE.name,
                    ticketNumber = nextTicketNumber,
                    status = TicketStatus.WAITING.name,
                    estimatedWaitMinutes = calculatedWait
                )
            }.await()

            Result.success(createdTicket)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, ticketRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateTicketPayment(
        shopId: String,
        ticketId: String,
        paymentStatus: PaymentStatus,
        paymentMethod: PaymentMethod
    ): Result<Unit> {
        val ticketRef = db.collection("shops").document(shopId)
            .collection("tickets").document(ticketId)
        return try {
            requireUserId()
            require(shopId.isNotBlank() && ticketId.isNotBlank())
            if (paymentStatus == PaymentStatus.PAID) {
                require(paymentMethod != PaymentMethod.NONE) { "Select Cash, Card, or UPI." }
            }
            db.runTransaction { tx ->
                val ticketSnap = tx.get(ticketRef)
                if (!ticketSnap.exists()) return@runTransaction
                val currentStatus = ticketSnap.getString("status") ?: TicketStatus.WAITING.name
                if (currentStatus == TicketStatus.COMPLETED.name || currentStatus == TicketStatus.CANCELLED.name) {
                    throw IllegalStateException("Cannot edit payment after ticket is completed or cancelled.")
                }

                val updates = mutableMapOf<String, Any>(
                    "paymentStatus" to paymentStatus.name,
                    "paymentMethod" to if (paymentStatus == PaymentStatus.PAID) {
                        paymentMethod.name
                    } else {
                        PaymentMethod.NONE.name
                    },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (paymentStatus == PaymentStatus.PAID) {
                    updates["paidAt"] = FieldValue.serverTimestamp()
                }
                tx.update(ticketRef, updates)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ticketRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateTicketStatus(
        shopId: String,
        ticketId: String,
        newStatus: TicketStatus,
        confirmPaymentMethod: PaymentMethod? = null
    ): Result<Unit> {
        val shopRef = db.collection("shops").document(shopId)
        val ticketRef = shopRef.collection("tickets").document(ticketId)
        return try {
            requireUserId()
            require(shopId.isNotBlank() && ticketId.isNotBlank())
            db.runTransaction { tx ->
                val ticketSnap = tx.get(ticketRef)
                val shopSnap = tx.get(shopRef)
                if (!ticketSnap.exists() || !shopSnap.exists()) return@runTransaction

                val currentStatus = ticketSnap.getString("status") ?: TicketStatus.WAITING.name
                if (currentStatus == TicketStatus.COMPLETED.name || currentStatus == TicketStatus.CANCELLED.name) {
                    return@runTransaction
                }

                val ticketNumber = (ticketSnap.getLong("ticketNumber") ?: 1L).toInt()
                val activeWaiting = (shopSnap.getLong("activeWaitingCount") ?: 0L).toInt()

                val ticketUpdates = mutableMapOf<String, Any>(
                    "status" to newStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (newStatus == TicketStatus.SERVING && ticketSnap.getTimestamp("servingStartedAt") == null) {
                    ticketUpdates["servingStartedAt"] = FieldValue.serverTimestamp()
                }
                if (newStatus == TicketStatus.COMPLETED) {
                    ticketUpdates["completedAt"] = FieldValue.serverTimestamp()
                    if (confirmPaymentMethod != null && confirmPaymentMethod != PaymentMethod.NONE) {
                        ticketUpdates["paymentStatus"] = PaymentStatus.PAID.name
                        ticketUpdates["paymentMethod"] = confirmPaymentMethod.name
                        ticketUpdates["paidAt"] = FieldValue.serverTimestamp()
                    }
                }
                tx.update(ticketRef, ticketUpdates)

                if (newStatus == TicketStatus.SERVING && currentStatus == TicketStatus.WAITING.name) {
                    tx.update(
                        shopRef,
                        mapOf(
                            "currentServingNumber" to ticketNumber,
                            "activeWaitingCount" to (activeWaiting - 1).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else if ((newStatus == TicketStatus.COMPLETED || newStatus == TicketStatus.CANCELLED) &&
                    currentStatus == TicketStatus.WAITING.name
                ) {
                    tx.update(
                        shopRef,
                        mapOf(
                            "activeWaitingCount" to (activeWaiting - 1).coerceAtLeast(0),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ticketRef.path)
            Result.failure(e)
        }
    }

    suspend fun cancelTicketAsCustomer(shopId: String, ticketId: String): Result<Long> {
        val shopRef = db.collection("shops").document(shopId)
        val ticketRef = shopRef.collection("tickets").document(ticketId)
        return try {
            val uid = requireUserId()
            require(shopId.isNotBlank() && ticketId.isNotBlank())
            val userRef = db.collection("users").document(uid)
            val historyRef = userRef.collection("history").document(ticketId)
            val walletRef = db.collection("wallets").document(uid)
            val refundedCoins = db.runTransaction { tx ->
                val ticketSnap = tx.get(ticketRef)
                val shopSnap = tx.get(shopRef)
                val userSnap = tx.get(userRef)
                val historySnap = tx.get(historyRef)
                val walletSnap = tx.get(walletRef)
                if (!ticketSnap.exists()) return@runTransaction 0L

                var refunded = 0L
                val currentStatus = ticketSnap.getString("status") ?: TicketStatus.WAITING.name
                if (currentStatus == TicketStatus.WAITING.name) {
                    tx.update(
                        ticketRef,
                        mapOf(
                            "status" to TicketStatus.CANCELLED.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    if (shopSnap.exists()) {
                        val activeWaiting = (shopSnap.getLong("activeWaitingCount") ?: 0L).toInt()
                        if (activeWaiting >= 1) {
                            tx.update(
                                shopRef,
                                mapOf(
                                    "activeWaitingCount" to (activeWaiting - 1),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                    if (historySnap.exists()) {
                        tx.update(
                            historyRef,
                            mapOf(
                                "status" to TicketStatus.CANCELLED.name,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }

                    val coinsRedeemed = ticketSnap.getLong("coinsRedeemed")?.coerceAtLeast(0L) ?: 0L
                    if (coinsRedeemed > 0L && walletSnap.exists()) {
                        val currentBalance = walletSnap.getLong("coinBalance")?.coerceAtLeast(0L) ?: 0L
                        val currentEarned = walletSnap.getLong("lifetimeEarned")?.coerceAtLeast(0L) ?: currentBalance
                        val currentRedeemed = walletSnap.getLong("lifetimeRedeemed")?.coerceAtLeast(0L) ?: 0L
                        val maxHeadroom = (currentEarned - currentBalance).coerceAtLeast(0L)
                        refunded = minOf(coinsRedeemed, currentRedeemed, maxHeadroom)
                        if (refunded > 0L) {
                            val shopName = shopSnap.getString("name")?.trim()?.ifBlank { "QueueMe Shop" }
                                ?: historySnap.getString("shopName")?.trim()?.ifBlank { "QueueMe Shop" }
                                ?: "QueueMe Shop"
                            tx.update(
                                walletRef,
                                mapOf(
                                    "coinBalance" to (currentBalance + refunded),
                                    "lifetimeRedeemed" to (currentRedeemed - refunded),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                            val refundTxRef = walletRef.collection("transactions").document("refund_${ticketId}")
                            tx.set(
                                refundTxRef,
                                mapOf(
                                    "userId" to uid,
                                    "type" to WalletTransactionType.REFUND.name,
                                    "amount" to refunded,
                                    "sourceApp" to "QueueMe",
                                    "shopId" to shopId,
                                    "shopName" to shopName.take(80),
                                    "ticketId" to ticketId,
                                    "note" to "Refunded coins after leaving waiting queue".take(200),
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                }
                if (userSnap.exists()) {
                    tx.update(
                        userRef,
                        mapOf(
                            "activeShopId" to "",
                            "activeTicketId" to "",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                refunded
            }.await()
            Result.success(refundedCoins)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, ticketRef.path)
            Result.failure(e)
        }
    }

    suspend fun syncTicketHistoryFromTicket(ticket: QueueTicketEntity): Result<Unit> {
        var docPath = "users"
        return try {
            val uid = requireUserId()
            if (ticket.customerUid != uid || ticket.id.isBlank()) {
                return Result.success(Unit)
            }
            val historyRef = db.collection("users").document(uid)
                .collection("history").document(ticket.id)
            docPath = historyRef.path
            val snap = historyRef.get().await()
            if (snap.exists()) {
                historyRef.update(
                    mapOf(
                        "status" to ticket.ticketStatus.name,
                        "paymentStatus" to ticket.ticketPaymentStatus.name,
                        "paymentMethod" to ticket.ticketPaymentMethod.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncCustomerHistoryLive(historyItems: List<TicketHistoryEntity>): Result<Unit> {
        var docPath = "users"
        return try {
            val uid = requireUserId()
            docPath = "users/$uid/history"
            val historyByTicketId = historyItems.associateBy { it.ticketId }
            val recentShopIds = historyItems.map { it.shopId }.filter { it.isNotBlank() }.distinct().take(10)

            for (shopId in recentShopIds) {
                val ticketsSnap = try {
                    db.collection("shops").document(shopId).collection("tickets")
                        .whereEqualTo("customerUid", uid)
                        .get()
                        .await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
                for (doc in ticketsSnap.documents) {
                    val liveTicket = doc.toObject(
                        QueueTicketEntity::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: continue
                    val existingHistory = historyByTicketId[liveTicket.id] ?: continue
                    val needsSync = existingHistory.status != liveTicket.ticketStatus.name ||
                        existingHistory.paymentStatus != liveTicket.ticketPaymentStatus.name ||
                        existingHistory.paymentMethod != liveTicket.ticketPaymentMethod.name
                    if (needsSync) {
                        db.collection("users").document(uid)
                            .collection("history").document(liveTicket.id)
                            .update(
                                mapOf(
                                    "status" to liveTicket.ticketStatus.name,
                                    "paymentStatus" to liveTicket.ticketPaymentStatus.name,
                                    "paymentMethod" to liveTicket.ticketPaymentMethod.name,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                            .await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearActiveTicketSession(): Result<Unit> {
        var docPath = "users"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            val snap = userRef.get().await()
            if (snap.exists()) {
                userRef.update(
                    mapOf(
                        "activeShopId" to "",
                        "activeTicketId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun delayTicket(shopId: String, ticketId: String, currentEstimatedWaitMinutes: Int, extraMinutes: Int = 5): Result<Unit> {
        val docPath = "shops/$shopId/tickets/$ticketId"
        return try {
            requireUserId()
            val updatedWait = (currentEstimatedWaitMinutes + extraMinutes).coerceIn(0, 1440)
            db.document(docPath).update(
                mapOf(
                    "estimatedWaitMinutes" to updatedWait,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun submitFeedback(
        shopId: String,
        shopOwnerId: String,
        ticketId: String,
        customerName: String,
        rating: Int,
        comment: String
    ): Result<Unit> {
        val feedbackRef = db.collection("shops").document(shopId).collection("feedbacks").document()
        return try {
            val uid = requireUserId()
            val cleanName = customerName.trim().ifBlank { "Customer" }.take(60)
            val safeRating = rating.coerceIn(1, 5)
            val cleanComment = comment.trim().take(500)
            val payload = mapOf(
                "shopId" to shopId,
                "shopOwnerId" to shopOwnerId,
                "customerUid" to uid,
                "ticketId" to ticketId,
                "customerName" to cleanName,
                "rating" to safeRating,
                "comment" to cleanComment,
                "createdAt" to FieldValue.serverTimestamp()
            )
            feedbackRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, feedbackRef.path)
            Result.failure(e)
        }
    }
}
