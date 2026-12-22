package io.github.tebben.kist.screenshots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import java.io.File

/** Pictures and files another app could hand over, served by [TestAttachmentProvider]. */
internal object TestPhotos {
    private val tones = listOf(0xFF3D6B8C, 0xFFD9A25F, 0xFF6E7F4E, 0xFF8C3D4F, 0xFF4A4F6B)

    fun photo(context: Context, n: Int): Uri {
        val file = File(context.cacheDir, "IMG_$n.png")
        val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val from = tones[(n - 1) % tones.size].toInt()
        Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 640f, 480f, from, 0xFFE8E2D4.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return uri(file.name)
    }

    fun pdf(context: Context, name: String): Uri = File(context.cacheDir, name).writeText("%PDF-1.4").let { uri(name) }

    private fun uri(name: String) = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/$name")
}
