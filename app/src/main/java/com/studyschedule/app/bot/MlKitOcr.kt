package com.studyschedule.app.bot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.studyschedule.app.textimport.TraditionalChinese
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * OCR 的一行文字。
 *
 * A1：保留 boundingBox 与置信度。此前只取 `result.text` 这个扁平字符串，
 * 坐标信息全部丢失，导致无法区分「软件工具栏」和「页面正文」。
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Int get() = (top + bottom) / 2
}

/** 一次识别的完整结果：逐行 + 图片尺寸（用于按比例判断“顶部功能区”） */
data class OcrResult(
    val lines: List<OcrLine>,
    val width: Int,
    val height: Int
) {
    val text: String get() = lines.joinToString("\n") { it.text }
    val isEmpty: Boolean get() = lines.isEmpty()
}

/** 本地 OCR：ML Kit 中文文字识别，离线、零 Token */
object MlKitOcr {

    private val client by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun download(url: String): Bitmap? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val bytes = response.body?.bytes() ?: return@use null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()

    /** 兼容旧调用：只取纯文本 */
    suspend fun recognize(bitmap: Bitmap): String = recognizeStructured(bitmap).text

    /**
     * 返回逐行结果（含坐标）。保持 ML Kit 的阅读顺序（上→下），
     * 不做重排，避免与识别器自身顺序产生偏差。
     */
    suspend fun recognizeStructured(bitmap: Bitmap): OcrResult =
        suspendCancellableCoroutine { continuation ->
            val empty = OcrResult(emptyList(), bitmap.width, bitmap.height)
            client.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    val lines = mutableListOf<OcrLine>()
                    result.textBlocks.forEach { block ->
                        block.lines.forEach { line ->
                            // ML Kit 在低质量输入上会输出繁体字形（预 → 預），统一归一化为简体
                            val text = TraditionalChinese.toSimplified(line.text.trim())
                            if (text.isNotEmpty()) {
                                val box = line.boundingBox
                                lines += OcrLine(
                                    text = text,
                                    left = box?.left ?: 0,
                                    top = box?.top ?: 0,
                                    right = box?.right ?: 0,
                                    bottom = box?.bottom ?: 0,
                                    confidence = runCatching { line.confidence }.getOrNull() ?: 0f
                                )
                            }
                        }
                    }
                    continuation.resume(OcrResult(lines, bitmap.width, bitmap.height))
                }
                .addOnFailureListener { continuation.resume(empty) }
        }
}
