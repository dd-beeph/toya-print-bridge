package com.toya.printbridge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

class PdfDocumentManager(private val context: Context) {

    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private val renderLock = Any()

    var currentFileName: String = "Dokumen tanpa nama.pdf"
        private set

    var pageCount: Int = 0
        private set

    fun openPdf(uri: Uri): Result<Int> {
        return synchronized(renderLock) {
            try {
                close()

                currentFileName = resolveFileName(uri)
                val tempFile = File(context.cacheDir, "preview_invoice.pdf")

                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                        }
                        output.flush()
                    }
                } ?: return Result.failure(IllegalStateException("File PDF tidak dapat dibuka."))

                if (tempFile.length() == 0L) {
                    return Result.failure(IllegalStateException("File PDF kosong atau rusak."))
                }

                val descriptor = ParcelFileDescriptor.open(
                    tempFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
                )
                val renderer = PdfRenderer(descriptor)

                if (renderer.pageCount <= 0) {
                    renderer.close()
                    descriptor.close()
                    return Result.failure(IllegalStateException("PDF tidak memiliki halaman."))
                }

                fileDescriptor = descriptor
                pdfRenderer = renderer
                pageCount = renderer.pageCount

                Result.success(pageCount)
            } catch (e: Exception) {
                close()
                Result.failure(e)
            }
        }
    }

    fun renderPage(pageIndex: Int, targetWidthPx: Int = 1200): Bitmap? {
        return synchronized(renderLock) {
            val renderer = pdfRenderer ?: return null
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return null

            var page: PdfRenderer.Page? = null
            try {
                page = renderer.openPage(pageIndex)
                val aspectRatio = page.height.toFloat() / page.width.toFloat()
                val safeWidth = targetWidthPx.coerceIn(600, 1600)
                val safeHeight = (safeWidth * aspectRatio).toInt().coerceAtLeast(1)

                val bitmap = Bitmap.createBitmap(
                    safeWidth,
                    safeHeight,
                    Bitmap.Config.ARGB_8888
                )

                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)

                page.render(
                    bitmap,
                    null,
                    null,
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )
                bitmap
            } catch (e: Exception) {
                null
            } finally {
                page?.close()
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        var resultName: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    resultName = cursor.getString(nameIndex)
                }
            }
        }
        return resultName ?: uri.lastPathSegment ?: "Faktur.pdf"
    }

    fun close() {
        synchronized(renderLock) {
            try {
                pdfRenderer?.close()
            } catch (_: Exception) {
            }
            try {
                fileDescriptor?.close()
            } catch (_: Exception) {
            }
            pdfRenderer = null
            fileDescriptor = null
            pageCount = 0
        }
    }
}
