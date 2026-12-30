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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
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

    val density = LocalDensity.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171B24)),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.qr_overlay_title),
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )

                if (permissionDenied) {
                    Text(
                        text = stringResource(R.string.hotspot_permission_denied),
                        color = Color(0xFFFCA5A5),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                val statusText = when (hotspotState) {
                    HotspotState.Stopped -> stringResource(R.string.hotspot_stopped)
                    HotspotState.Starting -> stringResource(R.string.hotspot_starting)
                    is HotspotState.Active -> stringResource(R.string.hotspot_active)
                    is HotspotState.Error -> stringResource(R.string.hotspot_error, hotspotState.reasonCode)
                }
                Text(statusText, color = Color(0xFF94A3B8), fontSize = 12.sp)

                serverError?.let {
                    Text(stringResource(R.string.server_error, it), color = Color(0xFFFCA5A5), fontSize = 12.sp)
                }

                // Steps 1, 2, and 3 in one uniform row (generous breathing room in landscape)
                val itemModifier = if (isLandscape) Modifier.width(148.dp) else Modifier.weight(1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isLandscape) 12.dp else 0.dp),
                    horizontalArrangement = if (isLandscape) Arrangement.SpaceEvenly else Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // Step 1: Wi-Fi QR
                    StepColumn(
                        number = "1",
                        badgeColor = Color(0xFF2563EB),
                        title = stringResource(R.string.qr_step_wifi),
                        caption = if (hotspotState is HotspotState.Active) {
                            "${hotspotState.ssid}\n${hotspotState.password}"
                        } else {
                            ""
                        },
                        modifier = itemModifier,
                    ) {
                        if (wifiBitmap != null) {
                            Image(
                                bitmap = wifiBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.qr_step_wifi),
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
                                    text = statusText,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(6.dp),
                                )
                            }
                        }
                    }

                    // Step 2: URL QR
                    StepColumn(
                        number = "2",
                        badgeColor = Color(0xFF0EA5E9),
                        title = stringResource(R.string.qr_step_url),
                        caption = remoteUrl ?: (serverPort?.let { stringResource(R.string.server_port_badge, it) } ?: ""),
                        modifier = itemModifier,
                    ) {
                        if (urlBitmap != null) {
                            Image(
                                bitmap = urlBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.qr_step_url),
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
                                    text = if (serverPort != null) {
                                        stringResource(R.string.url_waiting_ip, serverPort)
                                    } else {
                                        stringResource(R.string.server_starting)
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(6.dp),
                                )
                            }
                        }
                    }

                    // Step 3: PIN (matching same square card model)
                    StepColumn(
                        number = "3",
                        badgeColor = Color(0xFFEAB308),
                        badgeTextColor = Color(0xFF0F172A),
                        title = stringResource(R.string.qr_step_pin),
                        caption = "",
                        containerColor = Color(0xFF0F131B),
                        modifier = itemModifier,
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val pinFontSp = with(density) { (maxWidth / 3.4f).toSp() }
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
                }

                if (hotspotState !is HotspotState.Active) {
                    Button(onClick = onStartHotspot, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.hotspot_start_btn))
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.dismiss))
                }
            }
        }
    }
}

@Composable
private fun StepColumn(
    number: String,
    badgeColor: Color,
    title: String,
    caption: String,
    modifier: Modifier = Modifier,
    badgeTextColor: Color = Color.White,
    containerColor: Color = Color.White,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                color = badgeTextColor,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(containerColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
        if (caption.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = caption,
                color = Color(0xFF94A3B8),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center,
                lineHeight = 11.sp,
            )
        }
    }
}
