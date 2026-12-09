package com.bakery.erp.presentation.splash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.StatusBarIcons
import com.bakery.erp.ui.brand.BrandWordmark
import kotlinx.coroutines.delay

/** Tiempo que el logo queda quieto después de animarse, antes de entrar a la app. */
private const val SPLASH_HOLD_MS = 450L

/** Red: si la animación nunca terminara (pestaña en segundo plano, etc.), se entra igual. */
private const val SPLASH_MAX_MS = 6_000L

/**
 * Splash de marca en Compose: logo completo animado (letras azules) sobre fondo blanco.
 * Funciona igual en Android, web e iOS. El splash nativo de Android 12+ usa el mismo blanco
 * (`Theme.App.Splash` en res/values/themes.xml) para que no se note el cambio.
 *
 * Se sale cuando el logo terminó de animarse (más [SPLASH_HOLD_MS]), no a tiempo fijo: en el
 * teléfono el arranque se salta cuadros y con un reloj fijo el splash se iba con el logo a medias.
 * [SPLASH_MAX_MS] evita que se quede atorado.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    // Fondo claro → íconos del sistema oscuros mientras se ve el splash.
    StatusBarIcons(darkIcons = true)

    val finish by rememberUpdatedState(onFinished)
    var logoComplete by remember { mutableStateOf(false) }
    LaunchedEffect(logoComplete) {
        if (logoComplete) {
            delay(SPLASH_HOLD_MS)
            finish()
        }
    }
    LaunchedEffect(Unit) {
        delay(SPLASH_MAX_MS)
        finish()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        BrandWordmark(
            animated = true,
            onFinished = { logoComplete = true },
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .widthIn(max = 360.dp)
                .padding(24.dp)
        )
    }
}
