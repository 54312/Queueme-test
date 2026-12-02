package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

val ALL_WEEKDAYS: List<String> = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
val DEFAULT_WORKING_DAYS: List<String> = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT")
const val DEFAULT_OPEN_TIME: String = "09:00 AM"
const val DEFAULT_CLOSE_TIME: String = "08:00 PM"

fun weekdayDisplayLabel(code: String): String = when (code.uppercase(Locale.US)) {
    "MON" -> "Mon"
    "TUE" -> "Tue"
    "WED" -> "Wed"
    "THU" -> "Thu"
    "FRI" -> "Fri"
    "SAT" -> "Sat"
    "SUN" -> "Sun"
    else -> code.take(3)
}

fun formatWorkingDaysSummary(days: List<String>): String {
    val normalized = ALL_WEEKDAYS.filter { it in days.map { d -> d.uppercase(Locale.US) } }
    if (normalized.isEmpty()) return "Closed"
    if (normalized.size == 7) return "Every day"
    if (normalized.size >= 3) {
        val indices = normalized.map { ALL_WEEKDAYS.indexOf(it) }
        val isContiguous = indices.zipWithNext().all { (a, b) -> b == a + 1 }
        if (isContiguous) {
            return "${weekdayDisplayLabel(normalized.first())}–${weekdayDisplayLabel(normalized.last())}"
        }
    }
    return normalized.joinToString(", ") { weekdayDisplayLabel(it) }
}

fun parseTimeToMinutesSinceMidnight(formatted: String): Int? {
    val trimmed = formatted.trim()
    val amPmRegex = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""", RegexOption.IGNORE_CASE)
    amPmRegex.matchEntire(trimmed)?.let { match ->
        val rawHour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (rawHour !in 1..12 || minute !in 0..59) return null
        val period = match.groupValues[3].uppercase(Locale.US)
        val hour24 = when {
            period == "AM" && rawHour == 12 -> 0
            period == "PM" && rawHour < 12 -> rawHour + 12
            else -> rawHour
        }
        return hour24 * 60 + minute
    }

    val militaryRegex = Regex("""^(\d{1,2}):(\d{2})$""")
    militaryRegex.matchEntire(trimmed)?.let { match ->
        val hour24 = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour24 !in 0..23 || minute !in 0..59) return null
        return hour24 * 60 + minute
    }
    return null
}

private fun calendarDayToCode(calendarDayOfWeek: Int): String = when (calendarDayOfWeek) {
    Calendar.MONDAY -> "MON"
    Calendar.TUESDAY -> "TUE"
    Calendar.WEDNESDAY -> "WED"
    Calendar.THURSDAY -> "THU"
    Calendar.FRIDAY -> "FRI"
    Calendar.SATURDAY -> "SAT"
    Calendar.SUNDAY -> "SUN"
    else -> "MON"
}

enum class TicketStatus {
    WAITING,
    SERVING,
    COMPLETED,
    CANCELLED
}

enum class PaymentStatus {
    UNPAID,
    PAID
}

enum class PaymentMethod {
    NONE,
    CASH,
    CARD,
    UPI;

    fun displayLabel(): String = when (this) {
        NONE -> "Unpaid"
        CASH -> "Cash"
        CARD -> "Card"
        UPI -> "UPI"
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

const val FREE_MAX_SHOPS = 1
const val SUBSCRIBED_MAX_SHOPS = 2

fun canActivateShopWithQuota(
    shopId: String,
    ownedShopsOrderedOldestFirst: List<ShopEntity>,
    maxShopsAllowed: Int
): Boolean {
    val index = ownedShopsOrderedOldestFirst.indexOfFirst { it.id == shopId }
    if (index < 0) return false
    return index < maxShopsAllowed.coerceAtLeast(FREE_MAX_SHOPS)
}

@Keep
@IgnoreExtraProperties
data class UserSessionEntity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val activeShopId: String = "",
    val activeTicketId: String = "",
    val maxShopsAllowed: Int = FREE_MAX_SHOPS,
    val subscriptionActive: Boolean = false,
    val redeemedPurchaseTokens: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val effectiveMaxShops: Int
        get() = if (subscriptionActive) {
            maxShopsAllowed.coerceIn(FREE_MAX_SHOPS, SUBSCRIBED_MAX_SHOPS)
        } else {
            FREE_MAX_SHOPS
        }
}

const val COINS_PER_CURRENCY_UNIT: Int = 100
const val DEFAULT_MAX_COIN_DISCOUNT_PERCENT: Int = 20

enum class WalletTransactionType {
    EARN,
    REDEEM,
    REFUND
}

@Keep
@IgnoreExtraProperties
data class WalletEntity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val coinBalance: Long = 0L,
    val lifetimeEarned: Long = 0L,
    val lifetimeRedeemed: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val equivalentCurrencyValue: Double
        get() = coinBalance.coerceAtLeast(0L) / COINS_PER_CURRENCY_UNIT.toDouble()
}

@Keep
@IgnoreExtraProperties
data class WalletTransactionEntity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val type: String = WalletTransactionType.EARN.name,
    val amount: Long = 0L,
    val sourceApp: String = "QueueMe",
    val shopId: String = "",
    val shopName: String = "",
    val ticketId: String = "",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    @get:Exclude
    val transactionType: WalletTransactionType
        get() = enumValues<WalletTransactionType>().firstOrNull { it.name == type } ?: WalletTransactionType.EARN
}

data class CoinDiscountQuote(
    val coinsUsed: Long = 0L,
    val discountAmount: Double = 0.0,
    val finalPrice: Double = 0.0,
    val maxAllowedDiscountAmount: Double = 0.0
)

fun computeCoinDiscount(
    subtotal: Double,
    coinBalance: Long,
    acceptsCoinDiscount: Boolean,
    maxDiscountPercent: Int = DEFAULT_MAX_COIN_DISCOUNT_PERCENT,
    coinsPerCurrencyUnit: Int = COINS_PER_CURRENCY_UNIT
): CoinDiscountQuote {
    val rawSubtotal = subtotal.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    if (!acceptsCoinDiscount || rawSubtotal <= 0.0 || coinBalance <= 0L || maxDiscountPercent <= 0 || coinsPerCurrencyUnit <= 0) {
        return CoinDiscountQuote(
            coinsUsed = 0L,
            discountAmount = 0.0,
            finalPrice = rawSubtotal,
            maxAllowedDiscountAmount = 0.0
        )
    }

    val safePercent = maxDiscountPercent.coerceIn(1, 50)
    val safeRate = coinsPerCurrencyUnit.coerceAtLeast(1)
    val rawPercentCap = rawSubtotal * (safePercent / 100.0)
    val maxCoinsByPercent = kotlin.math.floor(rawPercentCap * safeRate + 1e-9).toLong().coerceAtLeast(0L)
    val maxCoinsBySubtotal = kotlin.math.floor(rawSubtotal * safeRate + 1e-9).toLong().coerceAtLeast(0L)
    val maxUsableCoins = minOf(maxCoinsByPercent, maxCoinsBySubtotal).coerceAtLeast(0L)
    val coinsUsed = minOf(coinBalance.coerceAtLeast(0L), maxUsableCoins).coerceAtLeast(0L)

    val discountAmount = if (coinsUsed > 0L) {
        BigDecimal.valueOf(coinsUsed)
            .divide(BigDecimal.valueOf(safeRate.toLong()), 2, RoundingMode.DOWN)
            .toDouble()
            .coerceAtMost(rawSubtotal)
    } else {
        0.0
    }
    val maxAllowedDiscount = BigDecimal.valueOf(maxUsableCoins)
        .divide(BigDecimal.valueOf(safeRate.toLong()), 2, RoundingMode.DOWN)
        .toDouble()
    val finalPrice = BigDecimal.valueOf(rawSubtotal)
        .subtract(BigDecimal.valueOf(discountAmount))
        .max(BigDecimal.ZERO)
        .setScale(2, RoundingMode.HALF_UP)
        .toDouble()

    return CoinDiscountQuote(
        coinsUsed = coinsUsed,
        discountAmount = discountAmount,
        finalPrice = finalPrice,
        maxAllowedDiscountAmount = maxAllowedDiscount
    )
}

@Keep
@IgnoreExtraProperties
data class ShopEntity(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val category: String = "",
    val description: String = "",
    val shortCode: String = "",
    val averageWaitMinutesPerPerson: Int = 12,
    val acceptingQueue: Boolean = true,
    val acceptsCoinDiscount: Boolean = false,
    val maxCoinDiscountPercent: Int = DEFAULT_MAX_COIN_DISCOUNT_PERCENT,
    val coinsPerCurrencyUnit: Int = COINS_PER_CURRENCY_UNIT,
    val workingDays: List<String> = DEFAULT_WORKING_DAYS,
    val openTime: String = DEFAULT_OPEN_TIME,
    val closeTime: String = DEFAULT_CLOSE_TIME,
    val nextTicketNumber: Int = 0,
    val currentServingNumber: Int = 0,
    val activeWaitingCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val effectiveMaxCoinDiscountPercent: Int
        get() = maxCoinDiscountPercent.coerceIn(5, 50)

    @get:Exclude
    val effectiveCoinsPerCurrencyUnit: Int
        get() = coinsPerCurrencyUnit.takeIf { it in 1..10000 } ?: COINS_PER_CURRENCY_UNIT
    @get:Exclude
    val formattedWorkingDays: String
        get() = formatWorkingDaysSummary(workingDays)

    @get:Exclude
    val formattedWorkingHours: String
        get() {
            val open = openTime.ifBlank { DEFAULT_OPEN_TIME }
            val close = closeTime.ifBlank { DEFAULT_CLOSE_TIME }
            val daysSummary = formatWorkingDaysSummary(workingDays)
            return if (daysSummary == "Closed") {
                "Closed"
            } else {
                "$daysSummary • $open – $close"
            }
        }

    fun isWithinWorkingHours(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val activeDays = workingDays.map { it.uppercase(Locale.US) }.toSet()
        if (activeDays.isEmpty()) return false

        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val todayCode = calendarDayToCode(cal.get(Calendar.DAY_OF_WEEK))
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        val openMinutes = parseTimeToMinutesSinceMidnight(openTime.ifBlank { DEFAULT_OPEN_TIME }) ?: (9 * 60)
        val closeMinutes = parseTimeToMinutesSinceMidnight(closeTime.ifBlank { DEFAULT_CLOSE_TIME }) ?: (20 * 60)

        return if (openMinutes == closeMinutes) {
            todayCode in activeDays
        } else if (openMinutes < closeMinutes) {
            todayCode in activeDays && nowMinutes in openMinutes until closeMinutes
        } else {
            // Overnight hours (e.g., 6:00 PM to 2:00 AM)
            if (nowMinutes >= openMinutes) {
                todayCode in activeDays
            } else if (nowMinutes < closeMinutes) {
                cal.add(Calendar.DAY_OF_YEAR, -1)
                val yesterdayCode = calendarDayToCode(cal.get(Calendar.DAY_OF_WEEK))
                yesterdayCode in activeDays
            } else {
                false
            }
        }
    }

    @get:Exclude
    val isOpenForBooking: Boolean
        get() = acceptingQueue && isWithinWorkingHours()
}

enum class ServiceUnit(
    val shortLabel: String,
    val displayLabel: String,
    val stepAmount: Double,
    val isMeasurable: Boolean
) {
    ITEM("", "Item / Service", 1.0, false),
    KG("kg", "Kilogram (kg)", 0.25, true),
    GRAM("g", "Gram (g)", 50.0, true),
    LITRE("L", "Litre (L)", 0.25, true),
    ML("mL", "Millilitre (mL)", 50.0, true);

    companion object {
        fun fromName(raw: String?): ServiceUnit {
            if (raw.isNullOrBlank()) return ITEM
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: ITEM
        }
    }
}

fun roundQuantity(quantity: Double): Double {
    if (!quantity.isFinite() || quantity <= 0.0) return 0.0
    val clamped = quantity.coerceIn(0.0, 999.0)
    return BigDecimal.valueOf(clamped)
        .setScale(3, RoundingMode.HALF_UP)
        .toDouble()
}

fun formatQuantityNumber(quantity: Double): String {
    if (!quantity.isFinite() || quantity <= 0.0) return "0"
    val stripped = BigDecimal.valueOf(quantity)
        .setScale(3, RoundingMode.HALF_UP)
        .stripTrailingZeros()
    return if (stripped.scale() <= 0) {
        stripped.toBigInteger().toString()
    } else {
        stripped.toPlainString()
    }
}

fun ServiceUnit.formatQuantityWithUnit(quantity: Double): String {
    val num = formatQuantityNumber(quantity)
    return if (isMeasurable) "$num $shortLabel" else num
}

fun parseQuantityInput(raw: String): Double? {
    val normalized = raw.trim().replace(',', '.')
    if (normalized.isEmpty()) return 0.0
    val parsed = normalized.toDoubleOrNull() ?: return null
    if (!parsed.isFinite() || parsed < 0.0 || parsed > 999.0) return null
    return roundQuantity(parsed)
}

@Keep
@IgnoreExtraProperties
data class ServiceEntity(
    @DocumentId val id: String = "",
    val shopId: String = "",
    val shopOwnerId: String = "",
    val shopAcceptingQueue: Boolean = true,
    val name: String = "",
    val durationMinutes: Int = 15,
    val price: Double = 0.0,
    val unit: String = ServiceUnit.ITEM.name,
    val description: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val serviceUnit: ServiceUnit
        get() = ServiceUnit.fromName(unit)

    @Exclude
    fun formatPriceWithUnit(formattedPrice: String): String {
        return if (serviceUnit.isMeasurable) {
            "$formattedPrice / ${serviceUnit.shortLabel}"
        } else {
            formattedPrice
        }
    }
}

@Keep
@IgnoreExtraProperties
data class QueueTicketEntity(
    @DocumentId val id: String = "",
    val shopId: String = "",
    val shopOwnerId: String = "",
    val customerUid: String = "",
    val serviceId: String? = null,
    val serviceName: String = "General Service",
    val customerName: String = "",
    val customerPhone: String = "",
    val customerNote: String = "",
    val totalQuantity: Double = 1.0,
    val totalPrice: Double = 0.0,
    val originalPrice: Double = 0.0,
    val discountAmount: Double = 0.0,
    val coinsRedeemed: Long = 0L,
    val paymentStatus: String = PaymentStatus.UNPAID.name,
    val paymentMethod: String = PaymentMethod.NONE.name,
    val paidAt: Timestamp? = null,
    val ticketNumber: Int = 1,
    val status: String = TicketStatus.WAITING.name,
    val estimatedWaitMinutes: Int = 15,
    @ServerTimestamp val joinedAt: Timestamp? = null,
    val servingStartedAt: Timestamp? = null,
    val completedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val ticketStatus: TicketStatus
        get() = enumValues<TicketStatus>().firstOrNull { it.name == status } ?: TicketStatus.WAITING

    @get:Exclude
    val ticketPaymentStatus: PaymentStatus
        get() = enumValues<PaymentStatus>().firstOrNull { it.name == paymentStatus } ?: PaymentStatus.UNPAID

    @get:Exclude
    val ticketPaymentMethod: PaymentMethod
        get() = enumValues<PaymentMethod>().firstOrNull { it.name == paymentMethod } ?: PaymentMethod.NONE

    @get:Exclude
    val formattedToken: String
        get() = String.format(Locale.US, "Q-%03d", ticketNumber)
}

@Keep
@IgnoreExtraProperties
data class FeedbackEntity(
    @DocumentId val id: String = "",
    val shopId: String = "",
    val shopOwnerId: String = "",
    val customerUid: String = "",
    val ticketId: String = "",
    val customerName: String = "",
    val rating: Int = 5,
    val comment: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class TurnMilestone {
    NONE,
    NEXT_IN_LINE,
    NOW_SERVING
}

@Keep
@IgnoreExtraProperties
data class TicketHistoryEntity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val shopId: String = "",
    val shopName: String = "",
    val shopShortCode: String = "",
    val ticketId: String = "",
    val ticketNumber: Int = 1,
    val customerName: String = "",
    val serviceName: String = "General Walk-in",
    val customerNote: String = "",
    val totalQuantity: Double = 1.0,
    val totalPrice: Double = 0.0,
    val originalPrice: Double = 0.0,
    val discountAmount: Double = 0.0,
    val coinsRedeemed: Long = 0L,
    val status: String = TicketStatus.WAITING.name,
    val paymentStatus: String = PaymentStatus.UNPAID.name,
    val paymentMethod: String = PaymentMethod.NONE.name,
    @ServerTimestamp val joinedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val ticketStatus: TicketStatus
        get() = enumValues<TicketStatus>().firstOrNull { it.name == status } ?: TicketStatus.WAITING

    @get:Exclude
    val ticketPaymentStatus: PaymentStatus
        get() = enumValues<PaymentStatus>().firstOrNull { it.name == paymentStatus } ?: PaymentStatus.UNPAID

    @get:Exclude
    val ticketPaymentMethod: PaymentMethod
        get() = enumValues<PaymentMethod>().firstOrNull { it.name == paymentMethod } ?: PaymentMethod.NONE

    @get:Exclude
    val formattedToken: String
        get() = String.format(Locale.US, "Q-%03d", ticketNumber)
}

data class ServiceBreakdownItem(
    val name: String,
    val count: Int,
    val revenue: Double,
    val quantity: Double = count.toDouble(),
    val unitLabel: String = ""
)

data class OwnerDailyAnalytics(
    val totalTicketsToday: Int = 0,
    val completedCountToday: Int = 0,
    val waitingCountToday: Int = 0,
    val servingCountToday: Int = 0,
    val cancelledCountToday: Int = 0,
    val collectedRevenueToday: Double = 0.0,
    val pendingRevenueToday: Double = 0.0,
    val cashRevenueToday: Double = 0.0,
    val cashCountToday: Int = 0,
    val cardRevenueToday: Double = 0.0,
    val cardCountToday: Int = 0,
    val upiRevenueToday: Double = 0.0,
    val upiCountToday: Int = 0,
    val topServicesToday: List<ServiceBreakdownItem> = emptyList()
)

fun computeDailyAnalytics(
    tickets: List<QueueTicketEntity>,
    nowMillis: Long = System.currentTimeMillis()
): OwnerDailyAnalytics {
    val todayCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val todayYear = todayCal.get(Calendar.YEAR)
    val todayDayOfYear = todayCal.get(Calendar.DAY_OF_YEAR)
    val itemCal = Calendar.getInstance()

    val todaysTickets = tickets.filter { ticket ->
        val refTimestamp = ticket.completedAt ?: ticket.paidAt ?: ticket.joinedAt
        if (refTimestamp == null) {
            true
        } else {
            itemCal.timeInMillis = refTimestamp.toDate().time
            itemCal.get(Calendar.YEAR) == todayYear && itemCal.get(Calendar.DAY_OF_YEAR) == todayDayOfYear
        }
    }

    var completed = 0
    var waiting = 0
    var serving = 0
    var cancelled = 0

    var collected = 0.0
    var pending = 0.0
    var cashRev = 0.0
    var cashCnt = 0
    var cardRev = 0.0
    var cardCnt = 0
    var upiRev = 0.0
    var upiCnt = 0

    data class Accumulator(
        var quantity: Double = 0.0,
        var unitLabel: String = "",
        var revenue: Double = 0.0
    )
    val serviceMap = linkedMapOf<String, Accumulator>()
    val unitQtyPrefixRegex = Regex("""^(\d+(?:\.\d+)?)\s*(kg|g|l|ml)\s+(.+)$""", RegexOption.IGNORE_CASE)
    val qtyPrefixRegex = Regex("""^(\d+(?:\.\d+)?)x\s+(.+)$""", RegexOption.IGNORE_CASE)

    for (ticket in todaysTickets) {
        when (ticket.ticketStatus) {
            TicketStatus.COMPLETED -> completed++
            TicketStatus.WAITING -> waiting++
            TicketStatus.SERVING -> serving++
            TicketStatus.CANCELLED -> cancelled++
        }

        val price = ticket.totalPrice.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        if (ticket.ticketPaymentStatus == PaymentStatus.PAID) {
            collected += price
            when (ticket.ticketPaymentMethod) {
                PaymentMethod.CASH -> {
                    cashCnt++
                    cashRev += price
                }
                PaymentMethod.CARD -> {
                    cardCnt++
                    cardRev += price
                }
                PaymentMethod.UPI -> {
                    upiCnt++
                    upiRev += price
                }
                PaymentMethod.NONE -> Unit
            }
        } else if (ticket.ticketStatus != TicketStatus.CANCELLED) {
            pending += price
        }

        if (ticket.ticketStatus != TicketStatus.CANCELLED) {
            val rawParts = ticket.serviceName
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty { listOf("General Walk-in") }

            data class ParsedPart(val label: String, val qty: Double, val unitLabel: String)

            val parsedParts = rawParts.map { part ->
                val unitMatch = unitQtyPrefixRegex.matchEntire(part)
                val legacyMatch = if (unitMatch == null) qtyPrefixRegex.matchEntire(part) else null
                when {
                    unitMatch != null -> {
                        val qty = (unitMatch.groupValues[1].toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01)
                        val rawUnit = unitMatch.groupValues[2].lowercase(Locale.US)
                        val normalizedUnit = when (rawUnit) {
                            "l" -> "L"
                            "ml" -> "mL"
                            else -> rawUnit
                        }
                        val label = unitMatch.groupValues[3].trim().ifBlank { "General Walk-in" }
                        ParsedPart(label = label, qty = qty, unitLabel = normalizedUnit)
                    }
                    legacyMatch != null -> {
                        val qty = (legacyMatch.groupValues[1].toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01)
                        val label = legacyMatch.groupValues[2].trim().ifBlank { "General Walk-in" }
                        ParsedPart(label = label, qty = qty, unitLabel = "")
                    }
                    else -> {
                        val qty = if (rawParts.size == 1) {
                            ticket.totalQuantity.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
                        } else {
                            1.0
                        }
                        ParsedPart(label = part, qty = qty, unitLabel = "")
                    }
                }
            }
            val totalPartQty = parsedParts.sumOf { it.qty }.coerceAtLeast(0.01)
            val ticketRevContribution = if (ticket.ticketPaymentStatus == PaymentStatus.PAID) price else 0.0

            for (part in parsedParts) {
                val acc = serviceMap.getOrPut(part.label) { Accumulator() }
                acc.quantity = roundQuantity(acc.quantity + part.qty)
                if (acc.unitLabel.isBlank() && part.unitLabel.isNotBlank()) {
                    acc.unitLabel = part.unitLabel
                }
                acc.revenue += ticketRevContribution * (part.qty / totalPartQty)
            }
        }
    }

    val topServices = serviceMap.entries
        .map { (name, acc) ->
            ServiceBreakdownItem(
                name = name,
                count = acc.quantity.roundToInt().coerceAtLeast(1),
                revenue = acc.revenue,
                quantity = acc.quantity,
                unitLabel = acc.unitLabel
            )
        }
        .sortedWith(compareByDescending<ServiceBreakdownItem> { it.revenue }.thenByDescending { it.quantity })
        .take(5)

    return OwnerDailyAnalytics(
        totalTicketsToday = todaysTickets.size,
        completedCountToday = completed,
        waitingCountToday = waiting,
        servingCountToday = serving,
        cancelledCountToday = cancelled,
        collectedRevenueToday = collected,
        pendingRevenueToday = pending,
        cashRevenueToday = cashRev,
        cashCountToday = cashCnt,
        cardRevenueToday = cardRev,
        cardCountToday = cardCnt,
        upiRevenueToday = upiRev,
        upiCountToday = upiCnt,
        topServicesToday = topServices
    )
}

