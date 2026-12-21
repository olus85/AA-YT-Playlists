package app.olus.ytmusic.autolauncher.ui.theme

import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val ObsidianBg = Color(0xFF0A0C10)
val ObsidianSurface = Color(0xFF13161F)
val ObsidianSurfaceHigh = Color(0xFF1B1F2B)
val ObsidianSurfaceHighest = Color(0xFF252B3B)
val CrimsonPrimary = Color(0xFFFF3B5C)
val CrimsonContainer = Color(0xFF47121E)
val CyanSecondary = Color(0xFF4CC9F0)
val EmeraldSuccess = Color(0xFF2DD4A0)
val TextPrimary = Color(0xFFF5F7FA)
val TextSecondary = Color(0xFFA0A8BA)
val TextMuted = Color(0xFF6B7385)
val OutlineSubtle = Color(0xFF293042)

private val AutoBeatsColorScheme = darkColorScheme(
    primary = CrimsonPrimary,
    onPrimary = Color.White,
    primaryContainer = CrimsonContainer,
    onPrimaryContainer = Color(0xFFFFD8DF),
    secondary = CyanSecondary,
    onSecondary = ObsidianBg,
    secondaryContainer = Color(0xFF123442),
    onSecondaryContainer = Color(0xFFBDEFFF),
    tertiary = EmeraldSuccess,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = OutlineSubtle,
    outlineVariant = Color(0xFF1E2433),
    error = Color(0xFFFF5E74),
    onError = Color.White
)

private val AutoBeatsTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = TextSecondary),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = TextSecondary),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp)
)

private val AutoBeatsShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AutoBeatsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AutoBeatsColorScheme,
        typography = AutoBeatsTypography,
        shapes = AutoBeatsShapes,
        content = content
    )
}

@Composable
fun rememberDominantColor(imageUrl: String?, fallback: Color = Color(0xFF281622)): Color {
    val context = LocalContext.current
    var dominant by remember(imageUrl) { mutableStateOf(fallback) }

    LaunchedEffect(imageUrl) {
        if (imageUrl.isNullOrBlank()) {
            dominant = fallback
            return@LaunchedEffect
        }
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(96)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(req)
                val bmp = (result as? SuccessResult)?.drawable?.let { it as? BitmapDrawable }?.bitmap
                    ?: return@runCatching fallback
                val palette = Palette.from(bmp).generate()
                val swatch = palette.darkVibrantSwatch
                    ?: palette.vibrantSwatch
                    ?: palette.darkMutedSwatch
                    ?: palette.dominantSwatch
                swatch?.rgb?.let { Color(it) } ?: fallback
            }.getOrDefault(fallback)
        }
        dominant = color
    }
    return dominant
}
