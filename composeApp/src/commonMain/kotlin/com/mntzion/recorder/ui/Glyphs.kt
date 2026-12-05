package com.mntzion.recorder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

@Composable
internal fun Chevron() = Canvas(Modifier.size(10.dp)) {
    val stroke = 1.6.dp.toPx()
    drawLine(TextDim, Offset(0f, size.height * 0.3f), Offset(size.width / 2, size.height * 0.75f), stroke, StrokeCap.Round)
    drawLine(TextDim, Offset(size.width / 2, size.height * 0.75f), Offset(size.width, size.height * 0.3f), stroke, StrokeCap.Round)
}

@Composable
internal fun RecordGlyph() = Canvas(Modifier.size(34.dp)) { drawCircle(Color.White, size.minDimension / 2) }

@Composable
internal fun StopGlyph() = Canvas(Modifier.size(28.dp)) { drawRoundRect(Color.White, cornerRadius = CornerRadius(6.dp.toPx())) }

@Composable
internal fun PauseGlyph() = Canvas(Modifier.size(16.dp)) {
    val bar = Size(size.width * 0.28f, size.height)
    drawRect(TextMain, Offset(size.width * 0.14f, 0f), bar)
    drawRect(TextMain, Offset(size.width * 0.58f, 0f), bar)
}

@Composable
internal fun PlayGlyph() = Canvas(Modifier.size(14.dp)) {
    val path = Path().apply {
        moveTo(size.width * 0.2f, 0f)
        lineTo(size.width, size.height / 2)
        lineTo(size.width * 0.2f, size.height)
        close()
    }
    drawPath(path, TextMain)
}

@Composable
internal fun MoreGlyph() = Canvas(Modifier.size(16.dp)) {
    val radius = 1.7.dp.toPx()
    for (x in listOf(0.15f, 0.5f, 0.85f)) drawCircle(TextMain, radius, Offset(size.width * x, size.height / 2))
}
