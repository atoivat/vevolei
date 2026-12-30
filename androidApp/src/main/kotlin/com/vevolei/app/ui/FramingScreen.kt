package com.vevolei.app.ui

import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vevolei.app.R

@Composable
fun FramingScreen(
    lensFacing: Int,
    onToggleLens: () -> Unit,
    onReturn: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    DisposableEffect(lensFacing, lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var providerRef: ProcessCameraProvider? = null
        var previewRef: Preview? = null
        val listener = Runnable {
            runCatching {
                val provider = providerFuture.get()
                providerRef = provider
                val selector = selectCameraOrFallback(provider, lensFacing)
                val preview = Preview.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                            .build()
                    )
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                previewRef?.let { old -> runCatching { provider.unbind(old) } }
                previewRef = preview
                provider.bindToLifecycle(lifecycleOwner, selector, preview)
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            val preview = previewRef
            val provider = providerRef
            if (provider != null && preview != null) {
                runCatching { provider.unbind(preview) }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        // Rule-of-thirds alignment grid
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridColor = Color.White.copy(alpha = 0.28f)
            val stroke = 2f
            val thirdW = size.width / 3f
            val thirdH = size.height / 3f
            drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, size.height), stroke)
            drawLine(gridColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), stroke)
            drawLine(gridColor, Offset(0f, thirdH), Offset(size.width, thirdH), stroke)
            drawLine(gridColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), stroke)
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 12.dp),
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.65f),
        ) {
            val lensLabel = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                stringResource(R.string.lens_front)
            } else {
                stringResource(R.string.lens_rear)
            }
            Text(
                text = "${stringResource(R.string.framing_title)} · $lensLabel",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onToggleLens,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Cameraswitch, contentDescription = null, tint = Color.White)
                    Text(
                        text = " ${stringResource(R.string.action_switch_lens)}",
                        color = Color.White,
                    )
                }
                Button(
                    onClick = onReturn,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_return_scoreboard))
                }
            }
        }
    }
}

private fun selectCameraOrFallback(
    provider: ProcessCameraProvider,
    preferredLens: Int,
): CameraSelector {
    val preferred = CameraSelector.Builder().requireLensFacing(preferredLens).build()
    if (runCatching { provider.hasCamera(preferred) }.getOrDefault(false)) return preferred
    val fallback = if (preferredLens == CameraSelector.LENS_FACING_FRONT) {
        CameraSelector.LENS_FACING_BACK
    } else {
        CameraSelector.LENS_FACING_FRONT
    }
    return CameraSelector.Builder().requireLensFacing(fallback).build()
}
