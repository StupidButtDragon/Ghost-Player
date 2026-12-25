package tv.ghostcable.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/** Ghost Glass, the Android app's colours. */
object C {
    val backdrop = Brush.linearGradient(listOf(Color(0xFF040A0C), Color(0xFF0A2228), Color(0xFF12454C)))
    val solid = Color(0xFF071417); val panel = Color(0xB3050C0E); val cell = Color(0x591F5058); val hover = Color(0x8C1F5058); val chosen = Color(0xFF17525A)
    val accent = Color(0xFF3FE6DF); val text = Color(0xFFF0FFFE); val muted = Color(0xFF9DB9BA); val onAccent = Color(0xFF040A0C); val line = Color(0x337FF5EF); val bad = Color(0xFFFF9C8F); val record = Color(0xFFFF5A4E)
}

private val inter = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
    androidx.compose.ui.text.platform.Font("inter.ttf", w, variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w.weight))) })

@Composable
fun Look(content: @Composable () -> Unit) {
    val base = Typography()
    fun androidx.compose.ui.text.TextStyle.i() = copy(fontFamily = inter)
    MaterialTheme(darkColorScheme(primary = C.accent, onPrimary = C.onAccent, background = C.solid, surface = C.solid, onSurface = C.text, onBackground = C.text, onSurfaceVariant = C.muted, outline = Color(0xFF4C7478),
        surfaceContainer = Color(0xFF0E2A30), surfaceContainerHighest = Color(0xFF153A41), secondaryContainer = C.chosen, onSecondaryContainer = C.text, error = C.bad),
        typography = Typography(bodyLarge = base.bodyLarge.i(), bodyMedium = base.bodyMedium.i(), bodySmall = base.bodySmall.i(), labelLarge = base.labelLarge.i(), labelMedium = base.labelMedium.i(), labelSmall = base.labelSmall.i(), titleMedium = base.titleMedium.i())) {
        CompositionLocalProvider(LocalContentColor provides C.text, LocalTextStyle provides androidx.compose.ui.text.TextStyle(fontFamily = inter, fontSize = 14.sp, color = C.text)) { content() }
    }
}

@Composable
fun T(s: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, lines: Int = 1) =
    Text(s, modifier, color, size, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, lineHeight = size * 1.35f)

/** A row or card that lights up under the mouse. */
@Composable
fun Modifier.pressable(chosen: Boolean = false, radius: Dp = 8.dp, idle: Color = Color.Transparent, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    return clip(RoundedCornerShape(radius)).background(if (chosen) C.chosen else if (over) C.hover else idle).hoverable(source).clickable(source, null, onClick = onClick)
}

@Composable
fun IconBtn(icon: ImageVector, about: String, modifier: Modifier = Modifier, tint: Color = C.text, size: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(size + 16.dp).pressable(radius = 50.dp, onClick = onClick), Alignment.Center) { Icon(icon, about, Modifier.size(size), tint) }

@Composable
fun Btn(text: String, main: Boolean = true, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, enabled = enabled, shape = RoundedCornerShape(10.dp), colors = if (main) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(containerColor = C.chosen, contentColor = C.text)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), secret: Boolean = false, hint: String? = null, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, singleLine = true, placeholder = hint?.let { { Text(it, color = C.muted) } }, shape = RoundedCornerShape(10.dp),
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)

/** A picture from the playlist, or [name] in its place while there is none. */
@Composable
fun Picture(url: String?, name: String, modifier: Modifier, fit: Boolean = false, small: Boolean = false) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier, Alignment.Center) {
        if (!loaded) T(if (small) name.trim().take(1).uppercase() else name, Modifier.padding(4.dp), if (small) 13.sp else 12.sp, C.muted, lines = 5)
        if (!url.isNullOrBlank() && url.startsWith("http")) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = if (fit) ContentScale.Fit else ContentScale.Crop, onSuccess = { loaded = true })
    }
}

@Composable
fun Hint(title: String, text: String, busy: Boolean = false) = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    if (busy) { CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp); Spacer(Modifier.height(16.dp)) }
    T(title, size = 18.sp, weight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); T(text, Modifier.widthIn(max = 460.dp), color = C.muted, lines = 5)
}

fun clock(ms: Long): String = java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()))
fun span(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
