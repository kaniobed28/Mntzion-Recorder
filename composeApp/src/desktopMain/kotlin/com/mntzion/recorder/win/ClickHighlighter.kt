package com.mntzion.recorder.win

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.MouseInfo
import java.awt.Point
import java.awt.RenderingHints
import java.awt.Window
import javax.swing.JComponent
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.concurrent.thread

private const val LEFT_BUTTON = 0x01
private const val RIGHT_BUTTON = 0x02
private const val SIZE = 76
private const val LASTS_MS = 450

/**
 * Draws a ring on screen wherever the mouse is clicked, so that viewers of the video can follow.
 * The buttons are polled rather than hooked: a hook would delay the mouse whenever this app paused.
 */
class ClickHighlighter {
    @Volatile private var active = false
    private var worker: Thread? = null
    private val rings = mutableListOf<Ring>()
    private var next = 0

    @Synchronized
    fun setActive(wanted: Boolean) {
        if (wanted == active) return
        active = wanted
        if (wanted) {
            worker = thread(name = "clicks", isDaemon = true) { watch() }
        } else {
            worker?.join(500)
            worker = null
            SwingUtilities.invokeLater {
                rings.forEach { it.dispose() }
                rings.clear()
            }
        }
    }

    private fun watch() {
        var left = true
        var right = true
        while (active) {
            val leftNow = Desktops.isKeyDown(LEFT_BUTTON)
            val rightNow = Desktops.isKeyDown(RIGHT_BUTTON)
            if ((leftNow && !left) || (rightNow && !right)) {
                val at = MouseInfo.getPointerInfo()?.location
                val colour = if (rightNow && !right) Color(0x4A7DF0) else Color(0xF5B942)
                if (at != null) SwingUtilities.invokeLater { show(at, colour) }
            }
            left = leftNow
            right = rightNow
            Thread.sleep(10)
        }
    }

    private fun show(at: Point, colour: Color) {
        if (!active) return
        if (rings.size < 4) rings += Ring()
        rings[next++ % rings.size].play(at, colour)
    }

    private class Ring {
        private var started = 0L
        private var colour = Color.WHITE

        private val picture = object : JComponent() {
            override fun paintComponent(g: Graphics) {
                val progress = ((System.currentTimeMillis() - started) / LASTS_MS.toFloat()).coerceIn(0f, 1f)
                val g2 = g.create() as Graphics2D
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                val radius = (10 + 24 * progress).toInt()
                val fade = 1f - progress * progress
                fun tint(alpha: Int) = Color(colour.red, colour.green, colour.blue, (alpha * fade).toInt())
                g2.color = tint(80)
                g2.fillOval(SIZE / 2 - radius, SIZE / 2 - radius, radius * 2, radius * 2)
                g2.color = tint(255)
                g2.stroke = BasicStroke(3f)
                g2.drawOval(SIZE / 2 - radius, SIZE / 2 - radius, radius * 2, radius * 2)
                g2.dispose()
            }
        }

        private val window = JWindow().apply {
            type = Window.Type.UTILITY
            background = Color(0, 0, 0, 0)
            isAlwaysOnTop = true
            focusableWindowState = false
            contentPane = picture
            picture.isOpaque = false
            setSize(SIZE, SIZE)
        }

        private val animation: Timer = Timer(15) {
            if (System.currentTimeMillis() - started >= LASTS_MS) {
                window.isVisible = false
                (it.source as Timer).stop()
            } else {
                picture.repaint()
            }
        }

        fun play(at: Point, ringColour: Color) {
            colour = ringColour
            started = System.currentTimeMillis()
            window.setLocation(at.x - SIZE / 2, at.y - SIZE / 2)
            if (!window.isVisible) {
                window.isVisible = true
                Desktops.makeClickThrough(window)
            }
            picture.repaint()
            animation.restart()
        }

        fun dispose() {
            animation.stop()
            window.dispose()
        }
    }
}
