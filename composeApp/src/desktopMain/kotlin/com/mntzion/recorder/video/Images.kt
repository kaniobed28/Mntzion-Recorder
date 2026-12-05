package com.mntzion.recorder.video

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** Wraps one raw BGRA frame. The bytes are copied, so the buffer can be reused. */
fun bgraImage(pixels: ByteArray, width: Int, height: Int): ImageBitmap {
    val bitmap = Bitmap()
    bitmap.allocPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE))
    bitmap.installPixels(pixels)
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}

fun loadImage(file: File): ImageBitmap = Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()

/** A white disc on black, which ffmpeg uses as the transparency of a round camera picture. */
fun writeCircleMask(file: File, diameter: Int) {
    val image = BufferedImage(diameter, diameter, BufferedImage.TYPE_BYTE_GRAY)
    image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        color = Color.WHITE
        fillOval(0, 0, diameter, diameter)
        dispose()
    }
    file.parentFile.mkdirs()
    ImageIO.write(image, "png", file)
}
