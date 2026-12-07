package com.studyschedule.app.bot

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream

/** B1 用：把图片压成适合多模态接口的 base64 JPEG（长边 1568，质量 82） */
object ImagePayload {

    private const val MAX_EDGE = 1568
    private const val QUALITY = 82

    fun toBase64Jpeg(bitmap: Bitmap): String? = runCatching {
        val scaled = downscale(bitmap)
        val out = ByteArrayOutputStream()
        if (!scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) return null
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    private fun downscale(src: Bitmap): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= MAX_EDGE) return src
        val ratio = MAX_EDGE.toFloat() / longest
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
