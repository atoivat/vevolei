package com.vevolei.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.vevolei.app.R
import com.vevolei.shared.domain.PinValidator
import com.vevolei.shared.model.DisplayMode
import com.vevolei.shared.model.ScoreboardState
import com.vevolei.shared.model.Team

private val StandardRed = Color(0xFFE01E28)
private val StandardBlue = Color(0xFF144ED8)
private val NeonRed = Color(0xFFFF2E3B)
private val NeonBlue = Color(0xFF2E7BFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreboardScreen(
    state: ScoreboardState,
    pin: String,
    hotspotActive: Boolean,
    onScore: (Team, Int) -> Unit,
    onReset: () -> Unit,
    onToggleSides: () -> Unit,
    onSetDisplayMode: (DisplayMode) -> Unit,
    onSetNeonMaxBrightness: (Boolean) -> Unit,
    onSetAudioEnabled: (Boolean) -> Unit,
    onSetClipDuration: (Int) -> Unit,
    onUpdatePin: (String) -> Boolean,
    onOpenQr: () -> Unit,
    onToggleHotspot: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var showMenu by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val firstTeam = if (state.sidesSwapped) Team.BLUE else Team.RED
    val secondTeam = if (state.sidesSwapped) Team.RED else Team.BLUE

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
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onIncrement = { onScore(secondTeam, 1) },
                    onDecrement = { onScore(secondTeam, -1) },
                )
            }
        }

        // Minimal floating action pill (QR + expandable Menu)
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .safeDrawingPadding(),
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = if (state.displayMode == DisplayMode.NEON) 0.72f else 0.56f),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onOpenQr) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = stringResource(R.string.action_qr),
                        tint = Color.White,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_qr), color = Color.White, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                )
                TextButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.action_menu),
                        tint = Color.White,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_menu), color = Color.White, fontWeight = FontWeight.Bold)
                }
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
                currentPin = pin,
                hotspotActive = hotspotActive,
                onOpenQr = {
                    showMenu = false
                    onOpenQr()
                },
                onToggleMode = {
                    val next = if (state.displayMode == DisplayMode.STANDARD) {
                        DisplayMode.NEON
                    } else {
                        DisplayMode.STANDARD
                    }
                    onSetDisplayMode(next)
                },
                onToggleSides = onToggleSides,
                onSetNeonMaxBrightness = onSetNeonMaxBrightness,
                onSetAudioEnabled = onSetAudioEnabled,
                onSetClipDuration = onSetClipDuration,
                onUpdatePin = onUpdatePin,
                onRequestReset = {
                    showMenu = false
                    showResetDialog = true
                },
                onToggleHotspot = onToggleHotspot,
                onClose = { showMenu = false },
            )
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = Color(0xFF1B202C),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFCBD5E1),
            title = { Text(stringResource(R.string.reset_title)) },
            text = { Text(stringResource(R.string.reset_body)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    onClick = {
                        showResetDialog = false
                        onReset()
                    },
                ) {
                    Text(stringResource(R.string.reset_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = Color.White)
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeamHalf(
    team: Team,
    score: Int,
    displayMode: DisplayMode,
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
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        val digitCount = score.toString().length.coerceAtLeast(2)
        val baseSize = min(maxWidth / (digitCount * 0.68f), maxHeight * 0.68f)
        val fontSize: TextUnit = with(density) { baseSize.toSp() }

        Text(
            text = label,
            color = if (displayMode == DisplayMode.NEON) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.72f),
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 3.sp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp),
        )

        if (displayMode == DisplayMode.NEON) {
            NeonScoreDigits(text = score.toString(), fontSize = fontSize, color = accentColor)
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

        Text(
            text = stringResource(R.string.touch_hint),
            color = Color.White.copy(alpha = if (displayMode == DisplayMode.NEON) 0.25f else 0.42f),
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun NeonScoreDigits(
    text: String,
    fontSize: TextUnit,
    color: Color,
) {
    Box(contentAlignment = Alignment.Center) {
        // Outer glow stroke
        Text(
            text = text,
            color = color.copy(alpha = 0.28f),
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            style = TextStyle(
                fontFeatureSettings = "tnum",
                drawStyle = Stroke(width = 24f, join = StrokeJoin.Round, cap = StrokeCap.Round),
            ),
        )
        // Sharp neon outline
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            style = TextStyle(
                fontFeatureSettings = "tnum",
                drawStyle = Stroke(width = 8f, join = StrokeJoin.Round, cap = StrokeCap.Round),
            ),
        )
        // Crisp inner core
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            style = TextStyle(
                fontFeatureSettings = "tnum",
                drawStyle = Stroke(width = 2f, join = StrokeJoin.Round, cap = StrokeCap.Round),
            ),
        )
    }
}

@Composable
private fun HostControlDrawer(
    state: ScoreboardState,
    currentPin: String,
    hotspotActive: Boolean,
    onOpenQr: () -> Unit,
    onToggleMode: () -> Unit,
    onToggleSides: () -> Unit,
    onSetNeonMaxBrightness: (Boolean) -> Unit,
    onSetAudioEnabled: (Boolean) -> Unit,
    onSetClipDuration: (Int) -> Unit,
    onUpdatePin: (String) -> Boolean,
    onRequestReset: () -> Unit,
    onToggleHotspot: () -> Unit,
    onClose: () -> Unit,
) {
    var pinDraft by remember(currentPin) { mutableStateOf(currentPin) }
    var pinMessage by remember { mutableStateOf<String?>(null) }
    val pinSavedText = stringResource(R.string.pin_saved)
    val pinErrorText = stringResource(R.string.pin_error)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.menu_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onOpenQr, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_qr))
            }
            OutlinedButton(onClick = onToggleHotspot, modifier = Modifier.weight(1f)) {
                Text(
                    if (hotspotActive) stringResource(R.string.hotspot_stop_btn)
                    else stringResource(R.string.hotspot_start_btn),
                    color = Color.White,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onToggleMode, modifier = Modifier.weight(1f)) {
                Text(
                    if (state.displayMode == DisplayMode.STANDARD) stringResource(R.string.action_mode_neon)
                    else stringResource(R.string.action_mode_standard),
                    color = Color.White,
                )
            }
            OutlinedButton(onClick = onToggleSides, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_swap_sides), color = Color.White)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_camera), color = Color.Gray, fontSize = 12.sp)
            }
            OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_framing), color = Color.Gray, fontSize = 12.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onRequestReset,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.action_reset))
            }
            OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_save_clip), color = Color.Gray, fontSize = 12.sp)
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        // PIN Editor
        Text(stringResource(R.string.label_pin), color = Color(0xFFCBD5E1), fontWeight = FontWeight.SemiBold)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = pinDraft,
                onValueChange = { input ->
                    val digitsOnly = input.filter { it.isDigit() }.take(PinValidator.PIN_LENGTH)
                    pinDraft = digitsOnly
                    pinMessage = null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val ok = onUpdatePin(pinDraft)
                    pinMessage = if (ok) pinSavedText else pinErrorText
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
        pinMessage?.let {
            Text(it, color = Color(0xFF93C5FD), fontSize = 12.sp)
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

        // Clip Duration Setting (host-configured for Phase 2 + remote)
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

        // Optional audio setting (persisted now, wired in Phase 2)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.action_audio_setting), color = Color.White, modifier = Modifier.weight(1f))
            Switch(checked = state.audioEnabled, onCheckedChange = onSetAudioEnabled)
        }

        // Neon max brightness override
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.action_neon_brightness), color = Color.White, modifier = Modifier.weight(1f))
            Switch(checked = state.neonMaxBrightness, onCheckedChange = onSetNeonMaxBrightness)
        }

        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_close), color = Color.White)
        }
        Spacer(Modifier.height(16.dp))
    }
}
