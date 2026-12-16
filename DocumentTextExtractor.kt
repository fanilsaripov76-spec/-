package com.bankruptcy.helper.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ExtractedFileContent(
    val text: String,
    val pageCount: Int
)

class DocumentTextExtractor(private val context: Context) {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun extractFromUri(uri: Uri, mimeType: String?): ExtractedFileContent = withContext(Dispatchers.IO) {
        val type = mimeType?.lowercase().orEmpty()
        return@withContext when {
            type.contains("pdf") || uri.toString().lowercase().endsWith(".pdf") -> extractFromPdf(uri)
            type.startsWith("image/") -> extractFromImageUri(uri)
            else -> {
                val rawText = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                if (rawText.isNotBlank()) {
                    ExtractedFileContent(text = rawText, pageCount = 1)
                } else {
                    extractFromImageUri(uri)
                }
            }
        }
    }

    private suspend fun extractFromImageUri(uri: Uri): ExtractedFileContent {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return ExtractedFileContent(text = "", pageCount = 1)

        val recognized = recognizeBitmap(bitmap)
        bitmap.recycle()
        return ExtractedFileContent(text = recognized, pageCount = 1)
    }

    private suspend fun extractFromPdf(uri: Uri): ExtractedFileContent {
        val tempFile = File(context.cacheDir, "ocr_scan_${System.currentTimeMillis()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output -> input.copyTo(output) }
        }

        val fullText = StringBuilder()
        var pages = 1

        try {
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    pages = renderer.pageCount.coerceAtLeast(1)
                    for (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { page ->
                            val scale = 2
                            val bitmap = Bitmap.createBitmap(
                                page.width * scale,
                                page.height * scale,
                                Bitmap.Config.ARGB_8888
                            )
                            val destClip: Rect? = null
                            val transform: Matrix? = null
                            page.render(
                                bitmap,
                                destClip,
                                transform,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            val pageText = recognizeBitmap(bitmap)
                            bitmap.recycle()
                            if (pageText.isNotBlank()) {
                                fullText.appendLine(pageText)
                            }
                        }
                    }
                }
            }
        } finally {
            tempFile.delete()
        }

        return ExtractedFileContent(
            text = fullText.toString().trim(),
            pageCount = pages
        )
    }

    private suspend fun recognizeBitmap(bitmap: Bitmap): String {
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = recognizer.process(image).awaitTask()
            result.text
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { value ->
            if (cont.isActive) cont.resume(value)
        }
        addOnFailureListener { err ->
            if (cont.isActive) cont.resumeWithException(err)
        }
    }
}
