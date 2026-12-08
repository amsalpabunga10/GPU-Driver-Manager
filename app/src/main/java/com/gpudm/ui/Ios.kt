package com.gpudm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.gpudm.store.UiPrefs

val IosGray = Color(0xFF8E8E93)
val IosGreen = Color(0xFF30D158)
val IosRed = Color(0xFFFF453A)
val IosOrange = Color(0xFFFF9F0A)

val LocalCompact = compositionLocalOf { false }
val LocalAccent = compositionLocalOf { Color(0xFF0A84FF) }

val AccentPresets = listOf(
    "Biru" to 0xFF0A84FFL, "Ungu" to 0xFFBF5AF2L, "Hijau" to 0xFF30D158L, "Oranye" to 0xFFFF9F0AL,
    "Merah" to 0xFFFF453AL, "Pink" to 0xFFFF375FL, "Toska" to 0xFF64D2FFL, "Kuning" to 0xFFFFD60AL
)
val TextColorPresets = listOf(
    "Otomatis" to 0L, "Putih" to 0xFFFFFFFFL, "Hitam" to 0xFF000000L,
    "Abu terang" to 0xFFD1D1D6L, "Kuning" to 0xFFFFD60AL, "Hijau muda" to 0xFFB9F6CAL
)
val FontNames = listOf("Bawaan sistem", "Serif", "Monospace", "Cursive")

private fun TextStyle.scaled(f: Float, ff: FontFamily): TextStyle = copy(
    fontFamily = ff,
    fontSize = if (fontSize.isSpecified) fontSize * f else fontSize,
    lineHeight = if (lineHeight.isSpecified) lineHeight * f else lineHeight
)

@Composable
fun VortexTheme(p: UiPrefs, content: @Composable () -> Unit) {
    val dark = when (p.mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val accent = Color(p.accent)
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val card = if (dark) Color(0xFF1C1C1E) else Color.White
    val text = if (p.textColor != 0L) Color(p.textColor) else if (dark) Color.White else Color.Black
    val ff = when (p.font) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; 3 -> FontFamily.Cursive; else -> FontFamily.Default }
    val scheme = if (dark) darkColorScheme(
        primary = accent, onPrimary = Color.White, background = bg, onBackground = text,
        surface = card, onSurface = text, surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = IosGray,
        secondaryContainer = accent.copy(alpha = 0.25f), onSecondaryContainer = text
    ) else lightColorScheme(
        primary = accent, onPrimary = Color.White, background = bg, onBackground = text,
        surface = card, onSurface = text, surfaceVariant = Color(0xFFE5E5EA), onSurfaceVariant = IosGray,
        secondaryContainer = accent.copy(alpha = 0.18f), onSecondaryContainer = text
    )
    val t = Typography()
    val f = p.fontScale
    val typo = Typography(
        displayLarge = t.displayLarge.scaled(f, ff), displayMedium = t.displayMedium.scaled(f, ff),
        displaySmall = t.displaySmall.scaled(f, ff), headlineLarge = t.headlineLarge.scaled(f, ff),
        headlineMedium = t.headlineMedium.scaled(f, ff), headlineSmall = t.headlineSmall.scaled(f, ff),
        titleLarge = t.titleLarge.scaled(f, ff), titleMedium = t.titleMedium.scaled(f, ff),
        titleSmall = t.titleSmall.scaled(f, ff), bodyLarge = t.bodyLarge.scaled(f, ff),
        bodyMedium = t.bodyMedium.scaled(f, ff), bodySmall = t.bodySmall.scaled(f, ff),
        labelLarge = t.labelLarge.scaled(f, ff), labelMedium = t.labelMedium.scaled(f, ff),
        labelSmall = t.labelSmall.scaled(f, ff)
    )
    val r = p.radius
    val shapes = Shapes(
        extraSmall = RoundedCornerShape((r / 3).dp), small = RoundedCornerShape((r / 2).dp),
        medium = RoundedCornerShape(r.dp), large = RoundedCornerShape((r * 3 / 2).dp),
        extraLarge = RoundedCornerShape((r * 2).dp)
    )
    CompositionLocalProvider(LocalCompact provides p.compact, LocalAccent provides accent) {
        MaterialTheme(colorScheme = scheme, typography = typo, shapes = shapes, content = content)
    }
}

@Composable
fun IosScreen(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) { content() }
}

@Composable
fun LargeTitle(title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
        Text(title, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = IosGray)
    }
}

@Composable
fun IosSection(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (header != null) {
            Text(
                header.uppercase(), style = MaterialTheme.typography.labelSmall, color = IosGray,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
            )
        }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Column(content = content)
        }
        if (footer != null) {
            Text(
                footer, style = MaterialTheme.typography.bodySmall, color = IosGray,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)
            )
        }
    }
}

@Composable
fun IosDivider() {
    Box(
        Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp)
            .background(IosGray.copy(alpha = 0.35f))
    )
}

@Composable
fun StatusDot(color: Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
fun IosRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    dot: Color? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val v = if (LocalCompact.current) 8.dp else 13.dp
    val m = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    Row(
        Modifier.fillMaxWidth().then(m).padding(horizontal = 16.dp, vertical = v),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) { StatusDot(dot); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = IosGray)
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = IosGray)
        }
        if (onClick != null && trailing == null) {
            Spacer(Modifier.width(6.dp))
            Text("›", color = IosGray, fontSize = 20.sp)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

@Composable
fun IosSwitchRow(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    IosRow(
        title = title, subtitle = subtitle,
        trailing = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) }
    )
}

@Composable
fun IosAction(text: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    val c = when {
        !enabled -> IosGray
        destructive -> IosRed
        else -> LocalAccent.current
    }
    val v = if (LocalCompact.current) 8.dp else 13.dp
    Box(
        Modifier.fillMaxWidth().then(if (enabled) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = v)
    ) { Text(text, color = c, style = MaterialTheme.typography.bodyLarge) }
}

@Composable
fun MonoBlock(text: String, size: TextUnit = 11.sp) {
    Text(
        text, fontFamily = FontFamily.Monospace, fontSize = size,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

data class DialogSpec(
    val title: String,
    val options: List<Pair<String, String>>, // nilai -> label
    val current: String?,
    val onPick: (String) -> Unit
)

@Composable
fun ChoiceDialog(spec: DialogSpec, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(spec.title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(spec.options.size) { i ->
                    val (value, label) = spec.options[i]
                    Row(
                        Modifier.fillMaxWidth().clickable { spec.onPick(value); onDismiss() }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (value == spec.current) "●" else "○", color = LocalAccent.current)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}
