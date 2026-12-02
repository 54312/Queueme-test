package com.example.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.QueueTicketEntity
import com.example.ui.QueueNotification
import com.example.ui.UserMode
import com.example.ui.theme.*

@Composable
fun QueueMeTopBar(
    currentMode: UserMode,
    onModeChange: (UserMode) -> Unit,
    onTestAudio: () -> Unit,
    onOpenRoleSelector: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding() // CRITICAL: prevents collision with notification drawer & system status bar!
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // App Identity & Role Reset
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenRoleSelector() }
                    .padding(end = 6.dp)
                    .testTag("app_brand_header")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Slate900),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterList,
                        contentDescription = "QueueMe Logo",
                        tint = Amber500,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "QueueMe",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface,
                            letterSpacing = (-0.3).sp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Switch Role",
                            tint = Slate400,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = if (currentMode == UserMode.CUSTOMER) "Customer Mode" else "Shop Owner Console",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (currentMode == UserMode.CUSTOMER) Amber600 else Emerald600,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Controls: Sound Test & Mode Switcher Pill
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTestAudio,
                    modifier = Modifier
                        .size(48.dp) // Minimum 48dp touch target
                        .testTag("test_audio_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = "Test Audio Announcement",
                        tint = Slate600,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Unified Role Switcher Pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Slate100)
                        .border(1.dp, Slate200, RoundedCornerShape(24.dp))
                        .padding(3.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Customer Tab
                        val isCustomer = currentMode == UserMode.CUSTOMER
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (isCustomer) Slate900 else Color.Transparent)
                                .clickable { onModeChange(UserMode.CUSTOMER) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("switch_to_customer_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Customer",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isCustomer) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCustomer) Color.White else Slate600
                            )
                        }

                        // Provider Tab
                        val isProvider = currentMode == UserMode.SHOP_OWNER
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(if (isProvider) Slate900 else Color.Transparent)
                                .clickable { onModeChange(UserMode.SHOP_OWNER) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("switch_to_provider_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Shop Owner",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isProvider) FontWeight.Bold else FontWeight.Medium,
                                color = if (isProvider) Color.White else Slate600
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationBanner(
    notification: QueueNotification?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = notification != null,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        if (notification != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (notification.isDoneAnnouncement) Slate900 else Slate800
                ),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .border(
                        1.5.dp,
                        if (notification.isDoneAnnouncement) Amber500 else Slate600,
                        RoundedCornerShape(16.dp)
                    )
                    .clickable { onDismiss() }
                    .testTag("notification_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (notification.isDoneAnnouncement) Amber500 else Emerald500),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (notification.isDoneAnnouncement) Icons.Default.Campaign else Icons.Default.Check,
                            contentDescription = "Alert",
                            tint = Slate950,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = notification.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = notification.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate200
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            tint = Slate400,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RatingFeedbackDialog(
    ticket: QueueTicketEntity?,
    onDismiss: () -> Unit,
    onSubmit: (rating: Int, comment: String) -> Unit
) {
    if (ticket == null) return

    var rating by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("rating_feedback_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Emerald100),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ThumbUp,
                        contentDescription = "Rating",
                        tint = Emerald600,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Service Completed!",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Ticket ${ticket.formattedToken} • ${ticket.serviceName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600
                )

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "How was your experience?",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Slate700
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Star Rating Row
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 1..5) {
                        IconButton(
                            onClick = { rating = i },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("star_rating_$i")
                        ) {
                            Icon(
                                imageVector = if (i <= rating) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = "$i Stars",
                                tint = if (i <= rating) Amber500 else Slate400,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    placeholder = { Text("Leave a quick review or feedback (optional)...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("feedback_comment_input"),
                    shape = RoundedCornerShape(12.dp),
                    minLines = 3,
                    maxLines = 4
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("skip_feedback_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Skip")
                    }

                    Button(
                        onClick = { onSubmit(rating, comment) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("submit_feedback_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Slate900,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Submit", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
