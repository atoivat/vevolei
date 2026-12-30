package com.vevolei.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
    onStopHotspot: () -> Unit,
    onRefreshIp: () -> Unit,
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.88f))
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF171B24)),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.qr_overlay_title),
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )

                Text(
                    text = stringResource(R.string.qr_pin_label, pin),
                    color = Color(0xFFFDE047),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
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
                Text(statusText, color = Color(0xFFCBD5E1), fontSize = 13.sp)

                serverError?.let {
                    Text(stringResource(R.string.server_error, it), color = Color(0xFFFCA5A5), fontSize = 12.sp)
                }

                if (hotspotState is HotspotState.Active) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.qr_wifi_title),
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            wifiBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.qr_wifi_title),
                                    modifier = Modifier
                                        .size(164.dp)
                                        .background(Color.White, RoundedCornerShape(10.dp))
                                        .padding(6.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${hotspotState.ssid}\n${hotspotState.password}",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center,
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.qr_url_title),
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            if (urlBitmap != null) {
                                Image(
                                    bitmap = urlBitmap.asImageBitmap(),
                                    contentDescription = stringResource(R.string.qr_url_title),
                                    modifier = Modifier
                                        .size(164.dp)
                                        .background(Color.White, RoundedCornerShape(10.dp))
                                        .padding(6.dp),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(164.dp)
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
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(8.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = remoteUrl ?: (serverPort?.let { stringResource(R.string.server_port_badge, it) } ?: ""),
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hotspotState is HotspotState.Active) {
                        OutlinedButton(onClick = onRefreshIp, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.hotspot_refresh_ip), color = Color.White)
                        }
                        OutlinedButton(onClick = onStopHotspot, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.hotspot_stop_btn), color = Color.White)
                        }
                    } else {
                        Button(onClick = onStartHotspot, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.hotspot_start_btn))
                        }
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.dismiss))
                }
            }
        }
    }
}
