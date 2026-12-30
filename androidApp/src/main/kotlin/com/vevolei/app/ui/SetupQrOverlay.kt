package com.vevolei.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.vevolei.app.R
import com.vevolei.app.network.HotspotState
import com.vevolei.app.network.QrGenerator

@Composable
fun SetupQrOverlay(
    hotspotState: HotspotState,
    hostIp: String?,
    serverPort: Int?,
    serverError: String?,
    pin: String,
    permissionDenied: Boolean,
    onStartHotspot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val wifiPayload = remember(hotspotState) {
        if (hotspotState is HotspotState.Active) {
            QrGenerator.buildWifiPayload(hotspotState.ssid, hotspotState.password)
        } else {
            null
        }
    }
    val wifiBitmap = remember(wifiPayload) {
        wifiPayload?.let { QrGenerator.generateBitmap(it, 480) }
    }

    val remoteUrl = remember(hostIp, serverPort) {
        if (!hostIp.isNullOrBlank() && serverPort != null) "http://$hostIp:$serverPort" else null
    }
    val urlBitmap = remember(remoteUrl) {
        remoteUrl?.let { QrGenerator.generateBitmap(it, 480) }
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val statusText = when (hotspotState) {
        HotspotState.Stopped -> stringResource(R.string.hotspot_stopped)
        HotspotState.Starting -> stringResource(R.string.hotspot_starting)
        is HotspotState.Active -> stringResource(R.string.hotspot_active)
        is HotspotState.Error -> stringResource(R.string.hotspot_error, hotspotState.reasonCode)
    }
    val wifiCaption = if (hotspotState is HotspotState.Active) {
        "${hotspotState.ssid}\n${hotspotState.password}"
    } else {
        ""
    }
    val urlCaption = remoteUrl ?: (serverPort?.let { stringResource(R.string.server_port_badge, it) } ?: "")

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .padding(horizontal = if (isLandscape) 16.dp else 14.dp, vertical = if (isLandscape) 8.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        val overlayMaxWidth = maxWidth
        val overlayMaxHeight = maxHeight

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171B24)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isLandscape) 16.dp else 14.dp, vertical = if (isLandscape) 10.dp else 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.qr_overlay_title),
                    color = Color.White,
                    fontSize = if (isLandscape) 17.sp else 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )

                val subLine = when {
                    permissionDenied -> stringResource(R.string.hotspot_permission_denied)
                    serverError != null -> stringResource(R.string.server_error, serverError)
                    else -> statusText
                }
                val subColor = if (permissionDenied || serverError != null) Color(0xFFFCA5A5) else Color(0xFF94A3B8)
                Text(
                    text = subLine,
                    color = subColor,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (isLandscape) {
                    // Size each card dynamically so the entire row always fits inside screen width & height (no scroll).
                    val heightBudgetForSquare = overlayMaxHeight - 178.dp
                    val widthBudgetForSquare = (overlayMaxWidth - 112.dp) / 3f
                    val squareSize = min(heightBudgetForSquare, widthBudgetForSquare).coerceIn(88.dp, 168.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Top,
                    ) {
                        LandscapeStepCard(
                            number = "1",
                            badgeColor = Color(0xFF2563EB),
                            title = stringResource(R.string.qr_step_wifi),
                            caption = wifiCaption,
                            squareSize = squareSize,
                        ) {
                            QrOrPlaceholder(
                                bitmap = wifiBitmap,
                                description = stringResource(R.string.qr_step_wifi),
                                placeholderText = statusText,
                            )
                        }

                        LandscapeStepCard(
                            number = "2",
                            badgeColor = Color(0xFF0EA5E9),
                            title = stringResource(R.string.qr_step_url),
                            caption = urlCaption,
                            squareSize = squareSize,
                        ) {
                            QrOrPlaceholder(
                                bitmap = urlBitmap,
                                description = stringResource(R.string.qr_step_url),
                                placeholderText = if (serverPort != null) {
                                    stringResource(R.string.url_waiting_ip, serverPort)
                                } else {
                                    stringResource(R.string.server_starting)
                                },
                            )
                        }

                        LandscapeStepCard(
                            number = "3",
                            badgeColor = Color(0xFFEAB308),
                            badgeTextColor = Color(0xFF0F172A),
                            title = stringResource(R.string.qr_step_pin),
                            caption = "",
                            squareSize = squareSize,
                            containerColor = Color(0xFF0F131B),
                        ) {
                            PinDisplayBox(pin = pin)
                        }
                    }
                } else {
                    // Portrait: 3 stacked vertical cards using full screen width cleanly.
                    val squareSize = ((overlayMaxHeight - 190.dp) / 3f).coerceIn(96.dp, 148.dp)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PortraitStepCard(
                            number = "1",
                            badgeColor = Color(0xFF2563EB),
                            title = stringResource(R.string.qr_step_wifi),
                            caption = wifiCaption,
                            squareSize = squareSize,
                        ) {
                            QrOrPlaceholder(
                                bitmap = wifiBitmap,
                                description = stringResource(R.string.qr_step_wifi),
                                placeholderText = statusText,
                            )
                        }

                        PortraitStepCard(
                            number = "2",
                            badgeColor = Color(0xFF0EA5E9),
                            title = stringResource(R.string.qr_step_url),
                            caption = urlCaption,
                            squareSize = squareSize,
                        ) {
                            QrOrPlaceholder(
                                bitmap = urlBitmap,
                                description = stringResource(R.string.qr_step_url),
                                placeholderText = if (serverPort != null) {
                                    stringResource(R.string.url_waiting_ip, serverPort)
                                } else {
                                    stringResource(R.string.server_starting)
                                },
                            )
                        }

                        PortraitStepCard(
                            number = "3",
                            badgeColor = Color(0xFFEAB308),
                            badgeTextColor = Color(0xFF0F172A),
                            title = stringResource(R.string.qr_step_pin),
                            caption = "",
                            squareSize = squareSize,
                            containerColor = Color(0xFF171B24),
                        ) {
                            PinDisplayBox(pin = pin)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hotspotState !is HotspotState.Active) {
                        Button(
                            onClick = onStartHotspot,
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isLandscape) 38.dp else 44.dp),
                        ) {
                            Text(stringResource(R.string.hotspot_start_btn), maxLines = 1)
                        }
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(if (isLandscape) 38.dp else 44.dp),
                    ) {
                        Text(stringResource(R.string.dismiss), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PortraitStepCard(
    number: String,
    badgeColor: Color,
    title: String,
    caption: String,
    squareSize: Dp,
    badgeTextColor: Color = Color.White,
    containerColor: Color = Color.White,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F131B), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StepBadge(number = number, badgeColor = badgeColor, textColor = badgeTextColor, size = 36.dp)
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (caption.isNotEmpty()) {
                Text(
                    text = caption,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 14.sp,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(squareSize)
                .background(containerColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun LandscapeStepCard(
    number: String,
    badgeColor: Color,
    title: String,
    caption: String,
    squareSize: Dp,
    badgeTextColor: Color = Color.White,
    containerColor: Color = Color.White,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(squareSize + 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StepBadge(number = number, badgeColor = badgeColor, textColor = badgeTextColor, size = 28.dp)
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(squareSize)
                .background(containerColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (caption.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = caption,
                color = Color(0xFF94A3B8),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                lineHeight = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StepBadge(
    number: String,
    badgeColor: Color,
    textColor: Color = Color.White,
    size: Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(badgeColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = number,
            color = textColor,
            fontSize = if (size >= 34.dp) 20.sp else 16.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun QrOrPlaceholder(
    bitmap: android.graphics.Bitmap?,
    description: String,
    placeholderText: String,
) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = description,
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0F131B), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = placeholderText,
                color = Color(0xFF94A3B8),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(6.dp),
            )
        }
    }
}

@Composable
private fun PinDisplayBox(pin: String) {
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val pinFontSp = with(density) { (maxWidth / 3.3f).toSp() }
        Text(
            text = pin,
            color = Color(0xFFFDE047),
            fontSize = pinFontSp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}
