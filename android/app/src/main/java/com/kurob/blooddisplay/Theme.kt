package com.kurob.blooddisplay

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Bentuk Material 3 standar, hanya sedikit lebih membulat. */
private val BloodShapes = Shapes(
    extraSmall = RoundedCornerShape(4),
    small = RoundedCornerShape(6),
    medium = RoundedCornerShape(6),
    large = RoundedCornerShape(8),
    extraLarge = RoundedCornerShape(12),
)

/**
 * Tema Material 3 app. Warna dinamis (Material You) dari wallpaper perangkat dipakai bila
 * tersedia (Android 12+); selain itu skema bawaan app. Mode gelap mengikuti sistem.
 *
 * Warna seed-nya merah gelap (`primary` statis) sebagai identitas Blood Display bila
 * warna dinamis tidak dipakai.
 */
private val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF9E1B22),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9D7),
    onPrimaryContainer = Color(0xFF410003),
    secondary = Color(0xFF5F5A5E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DFE1),
    onSecondaryContainer = Color(0xFF1C1A1C),
    tertiary = Color(0xFF7D5700),
    onTertiary = Color.White,
    background = Color(0xFFFEF8F7),
    onBackground = Color(0xFF1C1B1B),
    surface = Color(0xFFFEF8F7),
    onSurface = Color(0xFF1C1B1B),
    surfaceVariant = Color(0xFFEEE1DF),
    onSurfaceVariant = Color(0xFF444547),
    outline = Color(0xFF747373),
    outlineVariant = Color(0xFFC4C7C5),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/**
 * Hitam AMOLED: semua permukaan tonal digelapkan ke hitam murni `#000000`, supaya pikselnya
 * benar-benar mati di layar AMOLED. Warna aksen tetap merah Blood Display.
 */
private val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFB3AE),
    onPrimary = Color(0xFF5F1416),
    primaryContainer = Color(0xFF7E2528),
    onPrimaryContainer = Color(0xFFFFD9D7),
    secondary = Color(0xFFCCC5C9),
    onSecondary = Color(0xFF322F32),
    secondaryContainer = Color(0xFF4A4549),
    onSecondaryContainer = Color(0xFFE8DFE1),
    tertiary = Color(0xFFFFBE24),
    onTertiary = Color(0xFF3D2F00),
    background = Color(0xFF010102),
    onBackground = Color(0xFFE6E2E0),
    surface = Color(0xFF010102),
    onSurface = Color(0xFFE6E2E0),
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFC4C7C3),
    surfaceContainerLowest = Color(0xFF010102),
    // Kartu gaya Pengaturan Samsung: abu sangat gelap #17171A di atas latar nyaris
    // hitam, tanpa border; pemisah antarbaris memakai outlineVariant yang tipis.
    surfaceContainerLow = Color(0xFF17171A),
    surfaceContainer = Color(0xFF1D1D21),
    surfaceContainerHigh = Color(0xFF232328),
    surfaceContainerHighest = Color(0xFF2A2A30),
    surfaceBright = Color(0xFF2A2A30),
    surfaceDim = Color(0xFF010102),
    outline = Color(0xFF8E918F),
    outlineVariant = Color(0xFF333338),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    scrim = Color.Black,
)

@Composable
fun BloodDisplayTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        // Mode gelap selalu skema AMOLED app ini: warna dinamis dari wallpaper akan
        // mengangkat permukaan ke abu-abu dan mengalahkan hitam murninya.
        darkTheme -> DarkColors
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.surface.toArgb()
            window.navigationBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colorScheme, shapes = BloodShapes, content = content)
}
