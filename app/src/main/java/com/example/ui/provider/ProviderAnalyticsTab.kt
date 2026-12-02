package com.example.ui.provider

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.OwnerDailyAnalytics
import com.example.data.model.formatQuantityNumber
import com.example.ui.theme.*
import com.example.util.formatCurrency
import java.util.Locale

@Composable
fun ProviderAnalyticsTabView(
    analytics: OwnerDailyAnalytics,
    avgRating: Double,
    feedbackCount: Int,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("provider_analytics_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Revenue Summary Hero Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Slate900),
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, Slate700, RoundedCornerShape(22.dp))
                    .testTag("analytics_revenue_hero_card")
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
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Emerald500)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "TODAY'S COLLECTED REVENUE",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Emerald500,
                                letterSpacing = 1.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Slate800
                        ) {
                            Text(
                                text = "${analytics.totalTicketsToday} tickets",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate200,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = formatCurrency(analytics.collectedRevenueToday),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        modifier = Modifier.testTag("analytics_collected_revenue_text")
                    )

                    HorizontalDivider(color = Slate800, thickness = 1.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.HourglassBottom,
                                contentDescription = null,
                                tint = Amber500,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Pending at Counter",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate200
                            )
                        }
                        Text(
                            text = formatCurrency(analytics.pendingRevenueToday),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Amber500,
                            modifier = Modifier.testTag("analytics_pending_revenue_text")
                        )
                    }
                }
            }
        }

        // Payment Method Splits (Cash / Card / UPI)
        item {
            Text(
                text = "Payment Breakdown Today",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PaymentMethodStatCard(
                    label = "Cash",
                    amount = formatCurrency(analytics.cashRevenueToday),
                    count = analytics.cashCountToday,
                    icon = Icons.Default.Payments,
                    accent = Emerald600,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("analytics_cash_card")
                )
                PaymentMethodStatCard(
                    label = "Card",
                    amount = formatCurrency(analytics.cardRevenueToday),
                    count = analytics.cardCountToday,
                    icon = Icons.Default.CreditCard,
                    accent = Amber700,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("analytics_card_card")
                )
                PaymentMethodStatCard(
                    label = "UPI",
                    amount = formatCurrency(analytics.upiRevenueToday),
                    count = analytics.upiCountToday,
                    icon = Icons.Default.QrCode2,
                    accent = Slate900,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("analytics_upi_card")
                )
            }
        }

        // Queue Throughput Grid
        item {
            Text(
                text = "Queue Throughput Today",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThroughputStatCard(
                    label = "Completed",
                    value = analytics.completedCountToday.toString(),
                    accent = Emerald600,
                    modifier = Modifier.weight(1f)
                )
                ThroughputStatCard(
                    label = "In Queue",
                    value = (analytics.waitingCountToday + analytics.servingCountToday).toString(),
                    accent = Amber600,
                    modifier = Modifier.weight(1f)
                )
                ThroughputStatCard(
                    label = "Cancelled",
                    value = analytics.cancelledCountToday.toString(),
                    accent = Rose500,
                    modifier = Modifier.weight(1f)
                )
                ThroughputStatCard(
                    label = "Avg Rating",
                    value = if (feedbackCount > 0) String.format(Locale.US, "%.1f★", avgRating) else "—",
                    accent = Slate700,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Top Services Today
        item {
            Text(
                text = "Top Services & Items Today",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (analytics.topServicesToday.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.BarChart,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No Bookings Recorded Today",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate700
                        )
                        Text(
                            text = "Once customers join your queue today, revenue and service volume appear here live.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600
                        )
                    }
                }
            }
        } else {
            val maxRevenue = analytics.topServicesToday.maxOf { it.revenue }
            val maxQty = analytics.topServicesToday.maxOf { it.quantity }.coerceAtLeast(0.01)
            items(analytics.topServicesToday, key = { it.name }) { item ->
                val qtyLabel = buildString {
                    append(formatQuantityNumber(item.quantity))
                    if (item.unitLabel.isNotBlank()) {
                        append(" ${item.unitLabel}")
                    }
                    append(" ordered")
                }
                val progressFraction = if (maxRevenue > 0.0) {
                    (item.revenue / maxRevenue).toFloat()
                } else {
                    (item.quantity / maxQty).toFloat()
                }.coerceIn(0.08f, 1f)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Slate200, RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$qtyLabel • ${formatCurrency(item.revenue)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Emerald600
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Amber500,
                            trackColor = Slate100
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentMethodStatCard(
    label: String,
    amount: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, Slate200, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Slate600
                )
            }
            Text(
                text = amount,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$count paid",
                style = MaterialTheme.typography.labelSmall,
                color = Slate400
            )
        }
    }
}

@Composable
private fun ThroughputStatCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, Slate200, RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Slate600,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
