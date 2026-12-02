package com.example

import com.example.billing.ShopBillingManager
import com.example.data.model.COINS_PER_CURRENCY_UNIT
import com.example.data.model.DEFAULT_CLOSE_TIME
import com.example.data.model.DEFAULT_MAX_COIN_DISCOUNT_PERCENT
import com.example.data.model.DEFAULT_OPEN_TIME
import com.example.data.model.DEFAULT_WORKING_DAYS
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentStatus
import com.example.data.model.QueueTicketEntity
import com.example.data.model.ServiceEntity
import com.example.data.model.ServiceUnit
import com.example.data.model.ShopEntity
import com.example.data.model.TicketHistoryEntity
import com.example.data.model.TicketStatus
import com.example.data.model.UserSessionEntity
import com.example.data.model.WalletEntity
import com.example.data.model.canActivateShopWithQuota
import com.example.data.model.computeCoinDiscount
import com.example.data.model.computeDailyAnalytics
import com.example.data.model.formatQuantityNumber
import com.example.data.model.formatQuantityWithUnit
import com.example.data.model.formatWorkingDaysSummary
import com.example.data.model.parseQuantityInput
import com.example.data.model.parseTimeToMinutesSinceMidnight
import com.example.data.model.roundQuantity
import com.example.ui.auth.TermsConsentStore
import com.example.util.GoogleQrScanner
import com.example.util.ShopCodeAllocator
import com.example.util.deviceCurrencySymbol
import com.example.util.formatCurrency
import com.example.util.formatTicketReceipt
import com.google.firebase.Timestamp
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.Locale

class WorkingHoursUnitTest {

    @Test
    fun `contiguous weekdays collapse cleanly into range`() {
        assertEquals("Mon–Sat", formatWorkingDaysSummary(DEFAULT_WORKING_DAYS))
        assertEquals("Mon–Fri", formatWorkingDaysSummary(listOf("MON", "TUE", "WED", "THU", "FRI")))
    }

    @Test
    fun `all seven days format as every day`() {
        assertEquals(
            "Every day",
            formatWorkingDaysSummary(listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"))
        )
    }

    @Test
    fun `non-contiguous weekdays preserve canonical order`() {
        assertEquals(
            "Mon, Wed, Fri",
            formatWorkingDaysSummary(listOf("FRI", "MON", "WED"))
        )
    }

    @Test
    fun `empty working days show closed`() {
        assertEquals("Closed", formatWorkingDaysSummary(emptyList()))
    }

    @Test
    fun `shop entity formats schedule string properly`() {
        val shop = ShopEntity(
            name = "Apex Salon",
            workingDays = DEFAULT_WORKING_DAYS,
            openTime = DEFAULT_OPEN_TIME,
            closeTime = DEFAULT_CLOSE_TIME
        )
        assertEquals("Mon–Sat • 09:00 AM – 08:00 PM", shop.formattedWorkingHours)
    }

    @Test
    fun `parseTimeToMinutesSinceMidnight parses standard 12h and 24h strings`() {
        assertEquals(0, parseTimeToMinutesSinceMidnight("12:00 AM"))
        assertEquals(9 * 60 + 30, parseTimeToMinutesSinceMidnight("09:30 AM"))
        assertEquals(12 * 60, parseTimeToMinutesSinceMidnight("12:00 PM"))
        assertEquals(20 * 60 + 15, parseTimeToMinutesSinceMidnight("08:15 PM"))
        assertEquals(14 * 60 + 5, parseTimeToMinutesSinceMidnight("14:05"))
        assertEquals(null, parseTimeToMinutesSinceMidnight("invalid"))
    }

    @Test
    fun `isWithinWorkingHours enforces working days and open-close boundaries`() {
        val shop = ShopEntity(
            name = "Apex Salon",
            workingDays = listOf("MON", "TUE", "WED", "THU", "FRI"),
            openTime = "09:00 AM",
            closeTime = "06:00 PM",
            acceptingQueue = true
        )

        val wedAt11am = calendarMillis(2026, Calendar.NOVEMBER, 25, 11, 0) // Wednesday
        val wedAt859am = calendarMillis(2026, Calendar.NOVEMBER, 25, 8, 59)
        val wedAt600pm = calendarMillis(2026, Calendar.NOVEMBER, 25, 18, 0)
        val satAt11am = calendarMillis(2026, Calendar.NOVEMBER, 28, 11, 0) // Saturday (off)

        assertTrue(shop.isWithinWorkingHours(wedAt11am))
        assertFalse(shop.isWithinWorkingHours(wedAt859am))
        assertFalse(shop.isWithinWorkingHours(wedAt600pm))
        assertFalse(shop.isWithinWorkingHours(satAt11am))
    }

    @Test
    fun `isWithinWorkingHours supports overnight schedule past midnight`() {
        val diner = ShopEntity(
            name = "Late Night Diner",
            workingDays = listOf("FRI"),
            openTime = "06:00 PM",
            closeTime = "02:00 AM",
            acceptingQueue = true
        )

        val friAt11pm = calendarMillis(2026, Calendar.NOVEMBER, 27, 23, 0) // Friday 11 PM
        val satAt1am = calendarMillis(2026, Calendar.NOVEMBER, 28, 1, 30) // Saturday 1:30 AM (Friday shift)
        val satAt3am = calendarMillis(2026, Calendar.NOVEMBER, 28, 3, 0)  // Saturday 3 AM (closed)

        assertTrue(diner.isWithinWorkingHours(friAt11pm))
        assertTrue(diner.isWithinWorkingHours(satAt1am))
        assertFalse(diner.isWithinWorkingHours(satAt3am))
    }

    @Test
    fun `currency formatter uses device country symbol and safe fallback`() {
        assertEquals("$", deviceCurrencySymbol(Locale.US))
        assertEquals("£", deviceCurrencySymbol(Locale.UK))
        assertTrue(deviceCurrencySymbol(Locale("en", "IN")).isNotBlank())
        assertEquals("$12.50", formatCurrency(12.5, Locale.US))
        assertEquals("£9.99", formatCurrency(9.99, Locale.UK))
        assertEquals("$", deviceCurrencySymbol(Locale.ENGLISH)) // language-only fallback
    }

    @Test
    fun `payment status and method enums map cleanly with safe fallbacks`() {
        assertEquals("Unpaid", PaymentMethod.NONE.displayLabel())
        assertEquals("Cash", PaymentMethod.CASH.displayLabel())
        assertEquals("Card", PaymentMethod.CARD.displayLabel())
        assertEquals("UPI", PaymentMethod.UPI.displayLabel())

        val paidTicket = QueueTicketEntity(
            paymentStatus = "PAID",
            paymentMethod = "UPI"
        )
        assertEquals(PaymentStatus.PAID, paidTicket.ticketPaymentStatus)
        assertEquals(PaymentMethod.UPI, paidTicket.ticketPaymentMethod)

        val unknownTicket = QueueTicketEntity(
            paymentStatus = "UNKNOWN_STATE",
            paymentMethod = "CRYPTO"
        )
        assertEquals(PaymentStatus.UNPAID, unknownTicket.ticketPaymentStatus)
        assertEquals(PaymentMethod.NONE, unknownTicket.ticketPaymentMethod)
    }

    @Test
    fun `user session effectiveMaxShops enforces 1 free shop and 2 shops when subscribed`() {
        assertEquals(1, UserSessionEntity(maxShopsAllowed = 0, subscriptionActive = false).effectiveMaxShops)
        assertEquals(1, UserSessionEntity(maxShopsAllowed = -2, subscriptionActive = false).effectiveMaxShops)
        assertEquals(1, UserSessionEntity().effectiveMaxShops)
        assertEquals(1, UserSessionEntity(maxShopsAllowed = 3, subscriptionActive = false).effectiveMaxShops)
        assertEquals(2, UserSessionEntity(maxShopsAllowed = 2, subscriptionActive = true).effectiveMaxShops)
        assertEquals(2, UserSessionEntity(maxShopsAllowed = 5, subscriptionActive = true).effectiveMaxShops)
    }

    @Test
    fun `canActivateShopWithQuota pauses extra shops above 1 until resubscribed`() {
        val shops = listOf(
            ShopEntity(id = "shop_primary", name = "Primary Branch"),
            ShopEntity(id = "shop_second", name = "Second Branch")
        )
        assertTrue(canActivateShopWithQuota("shop_primary", shops, maxShopsAllowed = 1))
        assertFalse(canActivateShopWithQuota("shop_second", shops, maxShopsAllowed = 1))

        assertTrue(canActivateShopWithQuota("shop_primary", shops, maxShopsAllowed = 2))
        assertTrue(canActivateShopWithQuota("shop_second", shops, maxShopsAllowed = 2))
        assertFalse(canActivateShopWithQuota("unknown_shop", shops, maxShopsAllowed = 2))
    }

    @Test
    fun `billing period formatter maps ISO durations and uses extra_shop_subscription product id`() {
        assertEquals("extra_shop_subscription", ShopBillingManager.EXTRA_SHOP_SUBSCRIPTION_PRODUCT_ID)
        assertEquals("/month", ShopBillingManager.formatBillingPeriod("P1M"))
        assertEquals("/year", ShopBillingManager.formatBillingPeriod("P1Y"))
        assertEquals("/week", ShopBillingManager.formatBillingPeriod("P1W"))
        assertEquals("/week", ShopBillingManager.formatBillingPeriod("P7D"))
        assertEquals("/3 months", ShopBillingManager.formatBillingPeriod("P3M"))
        assertEquals(null, ShopBillingManager.formatBillingPeriod(null))
        assertEquals(null, ShopBillingManager.formatBillingPeriod("INVALID"))
    }

    @Test
    fun `computeDailyAnalytics aggregates revenue by payment method and filters prior days`() {
        val todayNoon = calendarMillis(2026, Calendar.NOVEMBER, 28, 12, 0)
        val yesterdayNoon = calendarMillis(2026, Calendar.NOVEMBER, 27, 12, 0)
        val todayTs = Timestamp(Date(todayNoon))
        val yesterdayTs = Timestamp(Date(yesterdayNoon))

        val tickets = listOf(
            QueueTicketEntity(
                id = "t1",
                ticketNumber = 1,
                serviceName = "2x Classic Haircut, 1x Beard Trim",
                totalQuantity = 3.0,
                totalPrice = 75.0,
                status = TicketStatus.COMPLETED.name,
                paymentStatus = PaymentStatus.PAID.name,
                paymentMethod = PaymentMethod.CASH.name,
                joinedAt = todayTs,
                completedAt = todayTs
            ),
            QueueTicketEntity(
                id = "t2",
                ticketNumber = 2,
                serviceName = "Royal Shave",
                totalQuantity = 1.0,
                totalPrice = 40.0,
                status = TicketStatus.COMPLETED.name,
                paymentStatus = PaymentStatus.PAID.name,
                paymentMethod = PaymentMethod.UPI.name,
                joinedAt = todayTs,
                completedAt = todayTs
            ),
            QueueTicketEntity(
                id = "t3",
                ticketNumber = 3,
                serviceName = "Classic Haircut",
                totalQuantity = 1.0,
                totalPrice = 25.0,
                status = TicketStatus.SERVING.name,
                paymentStatus = PaymentStatus.PAID.name,
                paymentMethod = PaymentMethod.CARD.name,
                joinedAt = todayTs
            ),
            QueueTicketEntity(
                id = "t4",
                ticketNumber = 4,
                serviceName = "Kids Cut",
                totalQuantity = 1.0,
                totalPrice = 15.0,
                status = TicketStatus.WAITING.name,
                paymentStatus = PaymentStatus.UNPAID.name,
                paymentMethod = PaymentMethod.NONE.name,
                joinedAt = todayTs
            ),
            QueueTicketEntity(
                id = "t5",
                ticketNumber = 5,
                serviceName = "Beard Trim",
                totalQuantity = 1.0,
                totalPrice = 20.0,
                status = TicketStatus.CANCELLED.name,
                paymentStatus = PaymentStatus.UNPAID.name,
                paymentMethod = PaymentMethod.NONE.name,
                joinedAt = todayTs
            ),
            QueueTicketEntity(
                id = "old1",
                ticketNumber = 99,
                serviceName = "Yesterday Cut",
                totalQuantity = 1.0,
                totalPrice = 500.0,
                status = TicketStatus.COMPLETED.name,
                paymentStatus = PaymentStatus.PAID.name,
                paymentMethod = PaymentMethod.CASH.name,
                joinedAt = yesterdayTs,
                completedAt = yesterdayTs
            )
        )

        val analytics = computeDailyAnalytics(tickets, nowMillis = todayNoon)
        assertEquals(5, analytics.totalTicketsToday)
        assertEquals(2, analytics.completedCountToday)
        assertEquals(1, analytics.waitingCountToday)
        assertEquals(1, analytics.servingCountToday)
        assertEquals(1, analytics.cancelledCountToday)
        assertEquals(140.0, analytics.collectedRevenueToday, 0.001)
        assertEquals(15.0, analytics.pendingRevenueToday, 0.001)
        assertEquals(75.0, analytics.cashRevenueToday, 0.001)
        assertEquals(1, analytics.cashCountToday)
        assertEquals(25.0, analytics.cardRevenueToday, 0.001)
        assertEquals(1, analytics.cardCountToday)
        assertEquals(40.0, analytics.upiRevenueToday, 0.001)
        assertEquals(1, analytics.upiCountToday)
        assertEquals("Classic Haircut", analytics.topServicesToday.first().name)
        assertEquals(3, analytics.topServicesToday.first().count)
    }

    @Test
    fun `formatTicketReceipt formats complete receipt summary and TicketHistoryEntity builds token`() {
        val receipt = formatTicketReceipt(
            shopName = "Blade & Co.",
            formattedToken = "Q-007",
            customerName = "Liam",
            serviceSummary = "2x Classic Haircut",
            totalQuantity = 2.0,
            totalPrice = 50.0,
            paymentStatus = PaymentStatus.PAID,
            paymentMethod = PaymentMethod.UPI,
            ticketStatus = TicketStatus.COMPLETED,
            customerNote = "Window chair please",
            locale = Locale.US
        )
        assertTrue(receipt.contains("Blade & Co."))
        assertTrue(receipt.contains("Q-007"))
        assertTrue(receipt.contains("Liam"))
        assertTrue(receipt.contains("2x Classic Haircut (Qty: 2)"))
        assertTrue(receipt.contains("$50.00"))
        assertTrue(receipt.contains("Paid (UPI)"))
        assertTrue(receipt.contains("Window chair please"))

        val history = TicketHistoryEntity(ticketNumber = 14)
        assertEquals("Q-014", history.formattedToken)
    }

    @Test
    fun `shop code allocator uses 4 digits first and auto-expands to 5 then 6 digits when full`() {
        assertTrue(ShopCodeAllocator.isValidCode("1000"))
        assertTrue(ShopCodeAllocator.isValidCode("10482"))
        assertTrue(ShopCodeAllocator.isValidCode("999999"))
        assertFalse(ShopCodeAllocator.isValidCode("999"))
        assertFalse(ShopCodeAllocator.isValidCode("1234567"))
        assertFalse(ShopCodeAllocator.isValidCode("AB12"))

        // Normal case: chooses unused 4-digit code
        val firstCode = ShopCodeAllocator.nextCandidate(
            excludedCodes = setOf("1000", "4821"),
            random = Random(42)
        )
        assertTrue(firstCode != null && firstCode.length == 4)

        // When 4-digit tier (1000..9999) is saturated, automatically expands to 5 digits (10000..99999)
        val allFourDigitCodes = (1000..9999).map(Int::toString).toSet()
        val fiveDigitCode = ShopCodeAllocator.nextCandidate(
            excludedCodes = allFourDigitCodes,
            random = Random(42)
        )
        assertTrue(fiveDigitCode != null && fiveDigitCode.length == 5)
        assertTrue(fiveDigitCode!!.toInt() in 10000..99999)

        // When 5-digit tier is also saturated, automatically expands to 6 digits (100000..999999)
        val allFiveDigitCodes = (10000..99999).map(Int::toString).toSet()
        val sixDigitCode = ShopCodeAllocator.nextCandidate(
            excludedCodes = allFourDigitCodes + allFiveDigitCodes,
            random = Random(42)
        )
        assertTrue(sixDigitCode != null && sixDigitCode.length == 6)
        assertTrue(sixDigitCode!!.toInt() in 100000..999999)
    }

    @Test
    fun `qr payload parser extracts shopId and 4-to-6 digit shortCode cleanly`() {
        val withShopId = GoogleQrScanner.parseQrPayload("queueme://join?shopId=shop_999912_abc&code=10482")
        assertEquals("shop_999912_abc", withShopId.shopId)
        assertEquals("10482", withShopId.shortCode)
        assertEquals("10482", GoogleQrScanner.extractShopCode("queueme://join?shopId=shop_999912_abc&code=10482"))

        val legacyUri = GoogleQrScanner.parseQrPayload("queueme://join?code=4821")
        assertEquals(null, legacyUri.shopId)
        assertEquals("4821", legacyUri.shortCode)

        val rawSixDigit = GoogleQrScanner.parseQrPayload("904821")
        assertEquals(null, rawSixDigit.shopId)
        assertEquals("904821", rawSixDigit.shortCode)
    }

    @Test
    fun `service units and decimal quantity helpers format and parse weight and volume inputs`() {
        assertEquals(ServiceUnit.KG, ServiceUnit.fromName("KG"))
        assertEquals(ServiceUnit.LITRE, ServiceUnit.fromName("litre"))
        assertEquals(ServiceUnit.ITEM, ServiceUnit.fromName("UNKNOWN"))

        val rice = ServiceEntity(name = "Basmati Rice", price = 120.0, unit = ServiceUnit.KG.name)
        val milk = ServiceEntity(name = "Fresh Milk", price = 64.0, unit = ServiceUnit.LITRE.name)
        val haircut = ServiceEntity(name = "Haircut", price = 25.0, unit = ServiceUnit.ITEM.name)

        assertEquals("$120.00 / kg", rice.formatPriceWithUnit("$120.00"))
        assertEquals("$64.00 / L", milk.formatPriceWithUnit("$64.00"))
        assertEquals("$25.00", haircut.formatPriceWithUnit("$25.00"))

        assertEquals("2", formatQuantityNumber(2.0))
        assertEquals("2.5", formatQuantityNumber(2.5))
        assertEquals("1.25", formatQuantityNumber(1.25000001))
        assertEquals("2.5 kg", ServiceUnit.KG.formatQuantityWithUnit(2.5))
        assertEquals("1.25 L", ServiceUnit.LITRE.formatQuantityWithUnit(1.25))
        assertEquals(0.75, roundQuantity(0.25 + 0.5), 0.0001)

        assertEquals(2.5, parseQuantityInput("2.5")!!, 0.0001)
        assertEquals(1.25, parseQuantityInput("1,25")!!, 0.0001)
        assertEquals(0.0, parseQuantityInput("")!!, 0.0001)
        assertEquals(null, parseQuantityInput("-1.5"))
        assertEquals(null, parseQuantityInput("1000"))
    }

    @Test
    fun `decimal unit orders format receipts cleanly and aggregate into daily analytics`() {
        val todayNoon = calendarMillis(2026, Calendar.NOVEMBER, 28, 12, 0)
        val todayTs = Timestamp(Date(todayNoon))

        val receipt = formatTicketReceipt(
            shopName = "Fresh Mart",
            formattedToken = "Q-012",
            customerName = "Aarav",
            serviceSummary = "2.5 kg Basmati Rice, 1.25 L Fresh Milk",
            totalQuantity = 3.75,
            totalPrice = 380.0,
            paymentStatus = PaymentStatus.PAID,
            paymentMethod = PaymentMethod.CARD,
            ticketStatus = TicketStatus.COMPLETED,
            locale = Locale.US
        )
        assertTrue(receipt.contains("Items: 2.5 kg Basmati Rice, 1.25 L Fresh Milk (Qty: 3.75)"))
        assertTrue(receipt.contains("$380.00"))

        val analytics = computeDailyAnalytics(
            tickets = listOf(
                QueueTicketEntity(
                    id = "food1",
                    ticketNumber = 1,
                    serviceName = "2.5 kg Basmati Rice, 1.25 L Fresh Milk",
                    totalQuantity = 3.75,
                    totalPrice = 380.0,
                    status = TicketStatus.COMPLETED.name,
                    paymentStatus = PaymentStatus.PAID.name,
                    paymentMethod = PaymentMethod.CARD.name,
                    joinedAt = todayTs,
                    completedAt = todayTs
                )
            ),
            nowMillis = todayNoon
        )
        val top = analytics.topServicesToday.first()
        assertEquals("Basmati Rice", top.name)
        assertEquals(2.5, top.quantity, 0.001)
        assertEquals("kg", top.unitLabel)
        val second = analytics.topServicesToday[1]
        assertEquals("Fresh Milk", second.name)
        assertEquals(1.25, second.quantity, 0.001)
        assertEquals("L", second.unitLabel)
    }

    @Test
    fun `terms consent store exposes exact QueueMe terms url`() {
        assertEquals(
            "https://hundraath.blogspot.com/p/terms-of-services-queueme.html",
            TermsConsentStore.TERMS_OF_SERVICE_URL
        )
    }

    @Test
    fun `computeCoinDiscount respects opt-in, balance, cent flooring, and shop percentage cap`() {
        // Opt-in disabled -> no discount
        val disabledQuote = computeCoinDiscount(
            subtotal = 25.0,
            coinBalance = 1000L,
            acceptsCoinDiscount = false,
            maxDiscountPercent = DEFAULT_MAX_COIN_DISCOUNT_PERCENT
        )
        assertEquals(0L, disabledQuote.coinsUsed)
        assertEquals(0.0, disabledQuote.discountAmount, 0.001)
        assertEquals(25.0, disabledQuote.finalPrice, 0.001)

        // Zero balance -> no discount
        val zeroBalanceQuote = computeCoinDiscount(
            subtotal = 25.0,
            coinBalance = 0L,
            acceptsCoinDiscount = true
        )
        assertEquals(0L, zeroBalanceQuote.coinsUsed)
        assertEquals(25.0, zeroBalanceQuote.finalPrice, 0.001)

        // $25.00 order with 1000 coins and 20% cap -> max $5.00 off (500 coins)
        val cappedQuote = computeCoinDiscount(
            subtotal = 25.0,
            coinBalance = 1000L,
            acceptsCoinDiscount = true,
            maxDiscountPercent = 20
        )
        assertEquals(500L, cappedQuote.coinsUsed)
        assertEquals(5.0, cappedQuote.discountAmount, 0.001)
        assertEquals(20.0, cappedQuote.finalPrice, 0.001)

        // Partial coin balance (150 coins = $1.50 off)
        val partialQuote = computeCoinDiscount(
            subtotal = 25.0,
            coinBalance = 150L,
            acceptsCoinDiscount = true,
            maxDiscountPercent = 20
        )
        assertEquals(150L, partialQuote.coinsUsed)
        assertEquals(1.5, partialQuote.discountAmount, 0.001)
        assertEquals(23.5, partialQuote.finalPrice, 0.001)

        // Cent flooring: $12.34 * 20% = 2.468 -> floors to $2.46 (246 coins), final $9.88
        val flooredQuote = computeCoinDiscount(
            subtotal = 12.34,
            coinBalance = 5000L,
            acceptsCoinDiscount = true,
            maxDiscountPercent = 20
        )
        assertEquals(246L, flooredQuote.coinsUsed)
        assertEquals(2.46, flooredQuote.discountAmount, 0.001)
        assertEquals(9.88, flooredQuote.finalPrice, 0.001)

        // Custom 50% cap
        val fiftyPercentQuote = computeCoinDiscount(
            subtotal = 10.0,
            coinBalance = 1000L,
            acceptsCoinDiscount = true,
            maxDiscountPercent = 50
        )
        assertEquals(500L, fiftyPercentQuote.coinsUsed)
        assertEquals(5.0, fiftyPercentQuote.discountAmount, 0.001)
        assertEquals(5.0, fiftyPercentQuote.finalPrice, 0.001)
    }

    @Test
    fun `wallet entity and shop coin settings enforce defaults and bounds`() {
        assertEquals(100, COINS_PER_CURRENCY_UNIT)
        assertEquals(20, DEFAULT_MAX_COIN_DISCOUNT_PERCENT)

        val wallet = WalletEntity(userId = "u1", coinBalance = 350L)
        assertEquals(3.5, wallet.equivalentCurrencyValue, 0.001)

        val defaultShop = ShopEntity(name = "Cafe")
        assertFalse(defaultShop.acceptsCoinDiscount)
        assertEquals(20, defaultShop.effectiveMaxCoinDiscountPercent)
        assertEquals(100, defaultShop.effectiveCoinsPerCurrencyUnit)

        assertEquals(5, ShopEntity(maxCoinDiscountPercent = 1).effectiveMaxCoinDiscountPercent)
        assertEquals(50, ShopEntity(maxCoinDiscountPercent = 90).effectiveMaxCoinDiscountPercent)
    }

    @Test
    fun `formatTicketReceipt prints subtotal, coin discount, and net total when coins redeemed`() {
        val receipt = formatTicketReceipt(
            shopName = "Fresh Mart",
            formattedToken = "Q-019",
            customerName = "Maya",
            serviceSummary = "2.5 kg Basmati Rice",
            totalQuantity = 2.5,
            totalPrice = 20.0,
            paymentStatus = PaymentStatus.PAID,
            paymentMethod = PaymentMethod.UPI,
            ticketStatus = TicketStatus.COMPLETED,
            locale = Locale.US,
            originalPrice = 25.0,
            discountAmount = 5.0,
            coinsRedeemed = 500L
        )
        assertTrue(receipt.contains("Subtotal: $25.00"))
        assertTrue(receipt.contains("Coins Discount (500 coins): -$5.00"))
        assertTrue(receipt.contains("Total: $20.00"))
    }

    private fun calendarMillis(year: Int, month: Int, day: Int, hour24: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

