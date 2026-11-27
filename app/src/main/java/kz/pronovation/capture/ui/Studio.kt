package kz.pronovation.capture.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kz.pronovation.capture.Phase
import kz.pronovation.capture.R
import kz.pronovation.capture.Status
import kotlin.math.PI
import kotlin.math.sin

@Composable internal fun StudioIcon(@DrawableRes image: Int, modifier: Modifier = Modifier.size(22.dp),
                                    description: String? = null, tint: Color = LocalContentColor.current) {
    Icon(painterResource(image), description, modifier, tint)
}

@Composable internal fun StudioBrand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioIcon(R.drawable.studio_wave, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
        Text("ProNovation Solutions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun CallPanel(state: Status) {
    val c = MaterialTheme.colorScheme
    val recording = state.phase == Phase.RECORDING
    val live = recording || state.phase == Phase.CALL_DETECTED
    val saved = state.phase == Phase.SAVED
    val tint = when (state.phase) {
        Phase.SAVED -> c.tertiary
        Phase.ERROR -> c.error
        Phase.RECORDING, Phase.CALL_DETECTED -> c.primary
        else -> c.onSurfaceVariant
    }
    val symbol = when (state.phase) {
        Phase.SAVED -> R.drawable.studio_check
        Phase.ERROR -> R.drawable.studio_alert
        Phase.RECORDING -> R.drawable.studio_wave
        else -> R.drawable.studio_mic
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surfaceContainer)
        .drawBehind {
            if (live) drawRect(Brush.radialGradient(listOf(c.primary.copy(alpha = .16f), Color.Transparent),
                center = Offset(size.width * .83f, size.height * .35f), radius = size.width * .8f))
        }.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("WhatsApp", style = MaterialTheme.typography.headlineSmall)
                if (saved) {
                    Surface(color = c.tertiaryContainer, contentColor = c.onTertiaryContainer, shape = CircleShape) {
                        Text(state.message, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Spacer(Modifier.size(6.dp).background(tint, CircleShape))
                        Text(state.phase.label, style = MaterialTheme.typography.labelLarge, color = tint)
                    }
                    if (state.phase == Phase.IDLE || state.phase == Phase.ERROR || state.phase == Phase.SKIPPED)
                        Text(state.message, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Box(Modifier.size(78.dp).border(1.dp, tint.copy(alpha = .28f), CircleShape).padding(7.dp)
                .background(tint.copy(alpha = if (recording) .20f else .09f), CircleShape), contentAlignment = Alignment.Center) {
                StudioIcon(symbol, Modifier.size(29.dp), tint = tint)
            }
        }
        SignalTrace(live, recording, tint)
    }
}

@Composable private fun SignalTrace(live: Boolean, recording: Boolean, tint: Color) {
    val phase = if (live) {
        val animation = rememberInfiniteTransition(label = "Волна звонка")
        animation.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "Фаза")
    } else null
    Canvas(Modifier.fillMaxWidth().height(30.dp)) {
        val t = (phase?.value ?: 0f) * 2 * PI
        val path = Path()
        val mid = size.height / 2
        for (i in 0..180) {
            val u = i / 180.0
            val carrier = sin(u * 12 * PI - t) * .65 + sin(u * 28 * PI + t) * .35
            val envelope = sin(PI * u) * (.42 + .58 * sin(PI * 2 * u) * sin(PI * 2 * u))
            val amplitude = if (recording) 1f else if (live) .65f else .22f
            val y = mid - (mid * amplitude * carrier * envelope).toFloat()
            val x = (size.width * u).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tint.copy(alpha = if (live) .92f else .48f), style = Stroke(1.35.dp.toPx()))
    }
}

@Composable internal fun GroupTitle(@DrawableRes image: Int, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        StudioIcon(image, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable internal fun SettingRow(title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        StudioIcon(R.drawable.studio_arrow, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun ThemeSelector(theme: String, select: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(c.surfaceContainerHigh, RoundedCornerShape(16.dp)).selectableGroup().padding(3.dp)) {
        listOf("Системная", "Светлая", "Тёмная").forEach { choice ->
            val selected = theme == choice
            Box(Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                .background(if (selected) c.primaryContainer else Color.Transparent)
                .selectable(selected, role = Role.RadioButton, onClick = { select(choice) })
                .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(choice, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    color = if (selected) c.onPrimaryContainer else c.onSurfaceVariant)
            }
        }
    }
}
