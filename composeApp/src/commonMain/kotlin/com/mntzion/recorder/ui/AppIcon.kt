package com.mntzion.recorder.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter

object AppIcon : Painter() {
    override val intrinsicSize = Size(64f, 64f)

    override fun DrawScope.onDraw() {
        val r = size.minDimension / 2
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(Panel, r, center)
        drawCircle(TextMain, r * 0.72f, center, style = Stroke(r * 0.12f))
        drawCircle(RecordRed, r * 0.42f, center)
    }
}
