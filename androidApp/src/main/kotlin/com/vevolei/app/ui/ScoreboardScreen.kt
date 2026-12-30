package com.vevolei.app.ui

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.filled.WifiTetheringOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.vevolei.app.R
import com.vevolei.shared.model.ClipStatus
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team
import com.vevolei.shared.model.ThermalLevel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val StandardRed = Color(0xFFE01E28)
private val StandardBlue = Color(0xFF144ED8)
private val NeonRed = Color(0xFFFF1F3D)
private val NeonRedCore = Color(0xFFFFD6DC)
private val NeonBlue = Color(0xFF0096FF)
private val NeonBlueCore = Color(0xFFD6F0FF)
private const val HOLD_SAVE_DURATION_MS = 3000
private const val HOLD_POWER_DURATION_MS = 1500
private const val HOLD_RESET_DURATION_MS = 1500

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreboardScreen(
    state: ScoreboardState,
    connectionsActive: Boolean,
    onScore: (Team, Int) -> Unit,
    onReset: () -> Unit,
    onToggleSides: () -> Unit,
    onSetDisplayMode: (DisplayMode) -> Unit,
    onSetAudioEnabled: (Boolean) -> Unit,
    onSetClipDuration: (Int) -> Unit,
    onOpenQr: () -> Unit,
    onStartConnections: () -> Unit,
    onStopConnections: () -> Unit,
    onToggleCamera: () -> Unit,
    onOpenFraming: () -> Unit,
    onSaveClip: () -> Unit,
    savedClipUri: String? = null,
    onOpenSavedClip: (String) -> Unit = {},
    cameraError: String? = null,
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var showMenu by remember { mutableStateOf(false) }
    var cameraShakeTrigger by remember { mutableIntStateOf(0) }

    val cameraShakeOffsetX = remember { Animatable(0f) }
    val density = LocalDensity.current

    LaunchedEffect(cameraShakeTrigger) {
        if (cameraShakeTrigger == 0) return@LaunchedEffect
        val maxPx = with(density) { 10.dp.toPx() }
        val offsets = listOf(-maxPx, maxPx, -maxPx * 0.7f, maxPx * 0.7f, -maxPx * 0.35f, maxPx * 0.35f, 0f)
        for (target in offsets) {
            cameraShakeOffsetX.animateTo(target, animationSpec = tween(durationMillis = 55))
        }
    }

    val firstTeam = if (state.sidesSwapped) Team.BLUE else Team.RED
    val secondTeam = if (state.sidesSwapped) Team.RED else Team.BLUE

    val cameraOffHint = stringResource(R.string.clip_camera_off_hint)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (state.displayMode == DisplayMode.NEON) Color.Black else Color(0xFF0D0F14)),
    ) {
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                TeamHalf(
                    team = firstTeam,
                    score = if (firstTeam == Team.RED) state.red else state.blue,
                    displayMode = state.displayMode,
                    topClearance = 68.dp,
                    bottomClearance = 68.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onIncrement = { onScore(firstTeam, 1) },
                    onDecrement = { onScore(firstTeam, -1) },
                )
                Box(
                    modifier = Modifier
                        .width(if (state.displayMode == DisplayMode.NEON) 2.dp else 4.dp)
                        .fillMaxHeight()
                        .background(if (state.displayMode == DisplayMode.NEON) Color(0xFF262626) else Color.White),
                )
                TeamHalf(
                    team = secondTeam,
                    score = if (secondTeam == Team.RED) state.red else state.blue,
                    displayMode = state.displayMode,
                    topClearance = 68.dp,
                    bottomClearance = 68.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onIncrement = { onScore(secondTeam, 1) },
                    onDecrement = { onScore(secondTeam, -1) },
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                TeamHalf(
                    team = firstTeam,
                    score = if (firstTeam == Team.RED) state.red else state.blue,
                    displayMode = state.displayMode,
                    topClearance = 76.dp,
                    bottomClearance = 36.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onIncrement = { onScore(firstTeam, 1) },
                    onDecrement = { onScore(firstTeam, -1) },
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (state.displayMode == DisplayMode.NEON) 2.dp else 4.dp)
                        .background(if (state.displayMode == DisplayMode.NEON) Color(0xFF262626) else Color.White),
                )
                TeamHalf(
                    team = secondTeam,
                    score = if (secondTeam == Team.RED) state.red else state.blue,
                    displayMode = state.displayMode,
                    topClearance = 36.dp,
                    bottomClearance = 78.dp,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onIncrement = { onScore(secondTeam, 1) },
                    onDecrement = { onScore(secondTeam, -1) },
                )
            }
        }

        // Top-center cluster: [(Frame | Camera)] [Mic] (Frame visible only when camera is ON)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.offset { IntOffset(cameraShakeOffsetX.value.roundToInt(), 0) },
                ) {
                    if (state.cameraEnabled) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.56f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CircularStatusButton(
                                    icon = Icons.Default.CropFree,
                                    contentDescription = stringResource(R.string.cd_frame),
                                    active = true,
                                    size = 44.dp,
                                    onClick = onOpenFraming,
                                )
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(22.dp)
                                        .background(Color.White.copy(alpha = 0.24f)),
                                )
                                CircularStatusButton(
                                    icon = Icons.Default.Videocam,
                                    contentDescription = stringResource(R.string.cd_camera_on),
                                    active = true,
                                    size = 44.dp,
                                    onClick = onToggleCamera,
                                )
                            }
                        }
                    } else {
                        CircularStatusButton(
                            icon = Icons.Default.VideocamOff,
                            contentDescription = stringResource(R.string.cd_camera_off),
                            active = false,
                            onClick = onToggleCamera,
                        )
                    }
                }

                CircularStatusButton(
                    icon = if (state.audioEnabled && state.cameraEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                    contentDescription = stringResource(
                        if (state.audioEnabled && state.cameraEnabled) R.string.cd_mic_on else R.string.cd_mic_off
                    ),
                    active = state.audioEnabled && state.cameraEnabled,
                    onClick = {
                        if (!state.cameraEnabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            cameraShakeTrigger += 1
                            Toast.makeText(context, cameraOffHint, Toast.LENGTH_SHORT).show()
                        } else {
                            onSetAudioEnabled(!state.audioEnabled)
                        }
                    },
                )
            }

            // Thermal / camera error / clip status banner directly beneath top cluster
            val bannerText = when {
                state.thermalWarning == ThermalLevel.CRITICAL -> stringResource(R.string.thermal_critical)
                state.thermalWarning == ThermalLevel.SEVERE -> stringResource(R.string.thermal_severe)
                state.thermalWarning == ThermalLevel.MODERATE -> stringResource(R.string.thermal_moderate)
                !cameraError.isNullOrBlank() -> stringResource(R.string.camera_error_banner, cameraError)
                state.clipStatus == ClipStatus.SAVING -> stringResource(R.string.clip_saving)
                state.clipStatus == ClipStatus.SAVED -> stringResource(R.string.clip_saved)
                state.clipStatus == ClipStatus.FAILED -> stringResource(
                    R.string.clip_failed,
                    state.clipErrorCode ?: "error",
                )
                else -> null
            }
            val bannerBg = when {
                state.thermalWarning == ThermalLevel.CRITICAL ||
                    !cameraError.isNullOrBlank() ||
                    state.clipStatus == ClipStatus.FAILED -> Color(0xCC991B1B)
                state.thermalWarning == ThermalLevel.SEVERE ||
                    state.thermalWarning == ThermalLevel.MODERATE -> Color(0xCCB45309)
                state.clipStatus == ClipStatus.SAVED -> Color(0xCC15803D)
                else -> Color(0xCC1D4ED8)
            }
            if (bannerText != null) {
                val showOpenLink = state.clipStatus == ClipStatus.SAVED && !savedClipUri.isNullOrBlank()
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = bannerBg,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .then(
                            if (showOpenLink) {
                                Modifier.clickable { onOpenSavedClip(savedClipUri!!) }
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = bannerText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (showOpenLink) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(Color.White.copy(alpha = 0.45f)),
                            )
                            Text(
                                text = stringResource(R.string.action_open_clip),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textDecoration = TextDecoration.Underline,
                            )
                        }
                    }
                }
            }
        }

        // Center icon-only floating pill: [Clip | Swap | Menu]
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .safeDrawingPadding(),
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = if (state.displayMode == DisplayMode.NEON) 0.78f else 0.62f),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HoldToSaveClipButton(
                    cameraEnabled = state.cameraEnabled,
                    clipStatus = state.clipStatus,
                    contentDescription = stringResource(R.string.cd_save_clip),
                    buttonSize = 44.dp,
                    onDisabledTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        cameraShakeTrigger += 1
                        Toast.makeText(context, cameraOffHint, Toast.LENGTH_SHORT).show()
                    },
                    onSaveTriggered = onSaveClip,
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                )
                IconButton(onClick = onToggleSides) {
                    Icon(
                        imageVector = if (isLandscape) Icons.Default.SwapHoriz else Icons.Default.SwapVert,
                        contentDescription = stringResource(R.string.cd_swap_sides),
                        tint = Color.White,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                )
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.cd_menu),
                        tint = Color.White,
                    )
                }
            }
        }

        // Bottom-center cluster: [(Connections | Hold Power)]
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Grouped pill associating Connections (Wi-Fi) + Server Power (Wi-Fi visible only when server ON)
            if (connectionsActive) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.56f),
                ) {
                    Row(
                        modifier = Modifier
                            .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircularStatusButton(
                            icon = Icons.Default.PersonAdd,
                            contentDescription = stringResource(R.string.cd_wifi_setup),
                            active = true,
                            size = 44.dp,
                            onClick = onOpenQr,
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(22.dp)
                                .background(Color.White.copy(alpha = 0.24f)),
                        )
                        HoldHotspotButton(
                            active = true,
                            buttonSize = 44.dp,
                            contentDescription = stringResource(R.string.cd_connections_on),
                            onHoldCompleted = onStopConnections,
                        )
                    }
                }
            } else {
                HoldHotspotButton(
                    active = false,
                    buttonSize = 52.dp,
                    contentDescription = stringResource(R.string.cd_connections_off),
                    onHoldCompleted = onStartConnections,
                )
            }
        }
    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            containerColor = Color(0xFF171B24),
            contentColor = Color.White,
        ) {
            HostControlDrawer(
                state = state,
                onToggleMode = {
                    val next = if (state.displayMode == DisplayMode.STANDARD) {
                        DisplayMode.NEON
                    } else {
                        DisplayMode.STANDARD
                    }
                    onSetDisplayMode(next)
                },
                onSetClipDuration = onSetClipDuration,
                onResetConfirmed = {
                    showMenu = false
                    onReset()
                },
                onClose = { showMenu = false },
            )
        }
    }
}

@Composable
private fun HoldHotspotButton(
    active: Boolean,
    buttonSize: Dp,
    contentDescription: String,
    onHoldCompleted: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }

    val bgColor by animateColorAsState(
        targetValue = if (active) Color.White else Color(0xFF64748B),
        animationSpec = tween(220),
        label = "hotspotBg",
    )
    val iconColor by animateColorAsState(
        targetValue = if (active) Color(0xFF0F172A) else Color.White,
        animationSpec = tween(220),
        label = "hotspotIcon",
    )
    val trackColor = if (active) Color(0xFF0F172A).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.30f)
    val arcColor = if (active) Color(0xFFDC2626) else Color(0xFF22C55E)

    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(bgColor)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(active) {
                detectTapGestures(
                    onPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val animJob = scope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = HOLD_POWER_DURATION_MS,
                                    easing = LinearEasing,
                                ),
                            )
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onHoldCompleted()
                            progress.snapTo(0f)
                        }
                        val released = tryAwaitRelease()
                        if (released && animJob.isActive) {
                            animJob.cancel()
                            scope.launch { progress.snapTo(0f) }
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 3.5.dp.toPx()
            val inset = strokeWidth / 2f + 1.5.dp.toPx()
            val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth),
            )
            if (progress.value > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * progress.value,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }
        }
        Icon(
            imageVector = if (active) Icons.Default.WifiTethering else Icons.Default.WifiTetheringOff,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(24.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CircularStatusButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    size: Dp = 48.dp,
    onClick: () -> Unit,
) {
    val bgColor = if (active) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.16f)
    val iconColor = if (active) Color(0xFF0F172A) else Color.White.copy(alpha = 0.68f)
    val borderColor = if (active) Color.White else Color.White.copy(alpha = 0.28f)
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.5.dp, borderColor, CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun HoldToSaveClipButton(
    cameraEnabled: Boolean,
    clipStatus: ClipStatus,
    contentDescription: String,
    buttonSize: Dp = 48.dp,
    onDisabledTap: () -> Unit,
    onSaveTriggered: () -> Unit,
) {
    val isSaving = clipStatus == ClipStatus.SAVING
    val interactive = cameraEnabled && !isSaving
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }

    val bgColor = if (cameraEnabled) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.16f)
    val iconColor = if (cameraEnabled) Color(0xFF0F172A) else Color.White.copy(alpha = 0.62f)
    val trackColor = if (cameraEnabled) Color(0xFF0F172A).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.18f)

    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(bgColor)
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(cameraEnabled, isSaving) {
                detectTapGestures(
                    onPress = {
                        if (!interactive) {
                            if (!cameraEnabled) onDisabledTap()
                            tryAwaitRelease()
                            return@detectTapGestures
                        }

                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val animJob = scope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = HOLD_SAVE_DURATION_MS,
                                    easing = LinearEasing,
                                ),
                            )
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveTriggered()
                            progress.snapTo(0f)
                        }

                        val released = tryAwaitRelease()
                        if (released && animJob.isActive) {
                            animJob.cancel()
                            scope.launch { progress.snapTo(0f) }
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isSaving) {
            CircularProgressIndicator(
                modifier = Modifier.size(buttonSize - 6.dp),
                color = Color(0xFF0284C7),
                trackColor = trackColor,
                strokeWidth = 3.5.dp,
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 3.5.dp.toPx()
                val inset = strokeWidth / 2f + 1.5.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth),
                )
                if (progress.value > 0f) {
                    drawArc(
                        color = Color(0xFF0284C7),
                        startAngle = -90f,
                        sweepAngle = 360f * progress.value,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.Default.Movie,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(24.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeamHalf(
    team: Team,
    score: Int,
    displayMode: DisplayMode,
    topClearance: Dp,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 48.dp.toPx() }
    var dragAccumulated by remember { mutableFloatStateOf(0f) }

    val bgColor = when (displayMode) {
        DisplayMode.STANDARD -> if (team == Team.RED) StandardRed else StandardBlue
        DisplayMode.NEON -> Color.Black
    }
    val accentColor = if (team == Team.RED) NeonRed else NeonBlue
    val coreColor = if (team == Team.RED) NeonRedCore else NeonBlueCore
    val label = if (team == Team.RED) stringResource(R.string.team_red) else stringResource(R.string.team_blue)
    val interactionSource = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .background(bgColor)
            .pointerInput(team) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulated = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccumulated += dragAmount
                        if (dragAccumulated > swipeThresholdPx) {
                            dragAccumulated = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDecrement()
                        } else if (dragAccumulated < -swipeThresholdPx) {
                            dragAccumulated = 0f
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onIncrement()
                        }
                    },
                )
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onIncrement()
                },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDecrement()
                },
            )
            .padding(
                start = 20.dp,
                end = 20.dp,
                top = topClearance,
                bottom = bottomClearance,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val digitCount = score.toString().length.coerceAtLeast(2)
        val baseSize = min(maxWidth / (digitCount * 0.68f), maxHeight * 0.72f)
        val fontSize: TextUnit = with(density) { baseSize.toSp() }

        Text(
            text = label,
            color = if (displayMode == DisplayMode.NEON) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.72f),
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 3.sp,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (displayMode == DisplayMode.NEON) {
            NeonScoreDigits(
                text = score.toString(),
                fontSize = fontSize,
                color = accentColor,
                coreColor = coreColor,
            )
        } else {
            Text(
                text = score.toString(),
                color = Color.White,
                fontSize = fontSize,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.SansSerif,
                textAlign = TextAlign.Center,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun NeonScoreDigits(
    text: String,
    fontSize: TextUnit,
    color: Color,
    coreColor: Color,
) {
    val baseStyle = TextStyle(fontFeatureSettings = "tnum")
    Box(contentAlignment = Alignment.Center) {
        // Outer neon glow stroke
        Text(
            text = text,
            color = color.copy(alpha = 0.36f),
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.SansSerif,
            maxLines = 1,
            style = baseStyle.copy(
                drawStyle = Stroke(width = 28f, join = StrokeJoin.Round, cap = StrokeCap.Round),
            ),
        )
        // Bright neon outline
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.SansSerif,
            maxLines = 1,
            style = baseStyle.copy(
                drawStyle = Stroke(width = 12f, join = StrokeJoin.Round, cap = StrokeCap.Round),
            ),
        )
        // Bright whiter-tinted solid inner fill
        Text(
            text = text,
            color = coreColor,
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.SansSerif,
            maxLines = 1,
            style = baseStyle,
        )
    }
}

@Composable
private fun HostControlDrawer(
    state: ScoreboardState,
    onToggleMode: () -> Unit,
    onSetClipDuration: (Int) -> Unit,
    onResetConfirmed: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.menu_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedButton(onClick = onToggleMode, modifier = Modifier.weight(1f)) {
                Text(
                    if (state.displayMode == DisplayMode.STANDARD) stringResource(R.string.action_mode_neon)
                    else stringResource(R.string.action_mode_standard),
                    color = Color.White,
                )
            }
            HoldToResetButton(
                label = stringResource(R.string.action_reset_score),
                onResetConfirmed = onResetConfirmed,
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        Text(stringResource(R.string.label_clip_duration), color = Color(0xFFCBD5E1), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScoreboardState.ALLOWED_CLIP_DURATIONS.forEach { sec ->
                FilterChip(
                    selected = state.clipDurationSec == sec,
                    onClick = { onSetClipDuration(sec) },
                    label = { Text(stringResource(R.string.label_seconds, sec)) },
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_close), color = Color.White)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HoldToResetButton(
    label: String,
    modifier: Modifier = Modifier,
    onResetConfirmed: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }

    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFFDC2626))
            .semantics { this.contentDescription = label }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val animJob = scope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = HOLD_RESET_DURATION_MS,
                                    easing = LinearEasing,
                                ),
                            )
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onResetConfirmed()
                            progress.snapTo(0f)
                        }
                        val released = tryAwaitRelease()
                        if (released && animJob.isActive) {
                            animJob.cancel()
                            scope.launch { progress.snapTo(0f) }
                        }
                    },
                )
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 3.dp.toPx()
                val inset = strokeWidth / 2f
                val arcSize = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
                drawArc(
                    color = Color.White.copy(alpha = 0.25f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeWidth),
                )
                if (progress.value > 0f) {
                    drawArc(
                        color = Color.White,
                        startAngle = -90f,
                        sweepAngle = 360f * progress.value,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
