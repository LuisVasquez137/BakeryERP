package com.bakery.erp.presentation.splash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.StatusBarIcons
import com.bakery.erp.ui.brand.BRAND_WORDMARK_ANIMATION_MS
import com.bakery.erp.ui.brand.BrandWordmark
import kotlinx.coroutines.delay

/** Tiempo que el logo queda quieto después de animarse, antes de entrar a la app. */
private const val SPLASH_HOLD_MS = 450L

/**
 * Splash de marca en Compose: logo completo animado (letras azules) sobre fondo blanco.
 * Funciona igual en Android, web e iOS. El splash nativo de Android 12+ usa el mismo blanco
 * (`Theme.App.Splash` en res/values/themes.xml) para que no se note el cambio.
 *
 * El tiempo lo lleva este LaunchedEffect y no el fin de la animación: si la animación se
 * interrumpe, la app entra igual.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    // Fondo claro → íconos del sistema oscuros mientras se ve el splash.
    StatusBarIcons(darkIcons = true)

    LaunchedEffect(Unit) {
        delay(BRAND_WORDMARK_ANIMATION_MS + SPLASH_HOLD_MS)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        BrandWordmark(
            animated = true,
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .widthIn(max = 360.dp)
                .padding(24.dp)
        )
    }
}
