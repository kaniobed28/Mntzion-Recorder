package com.mntzion.recorder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.log10
import kotlin.math.roundToInt

private val Rounded = RoundedCornerShape(10.dp)

@Composable
internal fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDim)
        content()
    }
}

@Composable
internal fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, enabled: Boolean, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).clip(Rounded).background(Background).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (option in options) {
            val active = option == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(7.dp))
                    .background(if (active) Accent else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(option) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), fontSize = 13.sp, color = if (active) Color.White else TextDim, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun <T> Picker(caption: String, options: List<T>, selected: T?, label: (T) -> String, empty: String, enabled: Boolean, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(caption, Modifier.weight(0.3f), fontSize = 13.sp, color = TextDim)
        Box(Modifier.weight(0.7f).alpha(if (enabled) 1f else 0.5f)) {
            Row(
                Modifier.fillMaxWidth().clip(Rounded).border(1.dp, Outline, Rounded)
                    .clickable(enabled = enabled && options.isNotEmpty()) { open = true }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(selected?.let(label) ?: empty, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Chevron()
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(text = { Text(label(option), fontSize = 13.sp) }, onClick = {
                        open = false
                        onSelect(option)
                    })
                }
            }
        }
    }
}

@Composable
internal fun Toggle(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp)
            if (detail.isNotEmpty()) Text(detail, fontSize = 12.sp, color = TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
internal fun LevelMeter(peak: Float) {
    // Decibels, so that quiet sound is still visibly there.
    val fraction = if (peak <= 0.001f) 0f else ((20 * log10(peak) + 60) / 60).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Background)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(if (peak > 0.97f) Warn else Good))
    }
}

@Composable
internal fun VolumeSlider(value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Volume", fontSize = 12.sp, color = TextDim)
        Slider(
            value = value,
            onValueChange = { onChange((it * 20).roundToInt() / 20f) },
            valueRange = 0f..2f,
            enabled = enabled,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(28.dp),
        )
        Text("${(value * 100).roundToInt()}%", fontSize = 12.sp, color = TextDim)
    }
}

@Composable
internal fun SmallButton(text: String, enabled: Boolean = true, color: Color = PanelHigh, onClick: () -> Unit) {
    Text(
        text,
        Modifier.alpha(if (enabled) 1f else 0.5f).clip(Rounded).background(color)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        fontSize = 12.sp,
        color = TextMain,
    )
}
