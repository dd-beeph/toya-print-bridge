package com.toya.printbridge

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

object EscPosEncoder {

    // Satuan dasar vertikal Epson LX-310: 1 inci = 216 unit (1 pin = 3 unit = 1/72 inci)
    private const val UNITS_PER_INCH = 216
    private const val BAND_ADVANCE_UNITS = 24 // 8 pin x 3 unit = 24/216 inci (1/9 inci)

    fun encodeDocument(
        pageBitmaps: List<Bitmap>,
        settings: PrintSettings
    ): ByteArray {
        val output = ByteArrayOutputStream()

        // ESC @ : Reset printer ke kondisi awal
        output.write(byteArrayOf(0x1B, 0x40))

        // ESC U 1 : Mode cetak satu arah (Unidirectional) agar garis vertikal tabel lurus presisi
        output.write(byteArrayOf(0x1B, 0x55, 0x01))

        val repeatCount = settings.copies.coerceIn(1, 10)
        for (copyIndex in 0 until repeatCount) {
            for (bitmap in pageBitmaps) {
                encodeSinglePage(output, bitmap, settings)
            }
        }

        // Kembalikan ke mode dua arah standar setelah selesai
        output.write(byteArrayOf(0x1B, 0x55, 0x00))
        return output.toByteArray()
    }

    private fun encodeSinglePage(
        output: ByteArrayOutputStream,
        bitmap: Bitmap,
        settings: PrintSettings
    ) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val isHighQuality = settings.printQuality == PrintQuality.HIGH
        val verticalStepPx = if (isHighQuality) 2 else 1
        val bandPixelHeight = 8 * verticalStepPx

        var unitsAdvanced = 0
        var y = 0

        while (y < height) {
            val hasInkPass1 = bandHasInk(pixels, width, height, y, verticalStepPx)

            if (isHighQuality) {
                val hasInkPass2 = bandHasInk(pixels, width, height, y + 1, verticalStepPx)

                if (hasInkPass1) {
                    writeGraphicsBand(output, pixels, width, height, y, verticalStepPx)
                }
                // Geser jarum 1/216 inci ke bawah untuk tumpukan ketebalan 3-ply
                writeMicroFeed(output, 1)
                unitsAdvanced += 1

                if (hasInkPass2) {
                    writeGraphicsBand(output, pixels, width, height, y + 1, verticalStepPx)
                }
                // Lanjutkan sisa 23/216 inci agar total maju tepat 24/216 inci
                writeMicroFeed(output, BAND_ADVANCE_UNITS - 1)
                unitsAdvanced += (BAND_ADVANCE_UNITS - 1)
            } else {
                if (hasInkPass1) {
                    writeGraphicsBand(output, pixels, width, height, y, verticalStepPx)
                }
                writeMicroFeed(output, BAND_ADVANCE_UNITS)
                unitsAdvanced += BAND_ADVANCE_UNITS
            }

            y += bandPixelHeight
        }

        // Atur tarikan kertas akhir halaman agar tepat berhenti di garis sobekan faktur
        val targetPageUnits = (settings.pageLengthInch * UNITS_PER_INCH).roundToInt()
        when (settings.paperFeedMode) {
            PaperFeedMode.FORM_FEED -> {
                val remaining = targetPageUnits - unitsAdvanced
                if (remaining > 0) {
                    writeMicroFeed(output, remaining)
                }
            }
            PaperFeedMode.TEAR_OFF -> {
                // Maju ke akhir halaman ditambah ~0,85 inci (184 unit) menuju pisau sobek
                val remainingToEnd = (targetPageUnits - unitsAdvanced).coerceAtLeast(0)
                writeMicroFeed(output, remainingToEnd + 184)
            }
            PaperFeedMode.NONE -> {
                // Berhenti tepat di baris terakhir yang dicetak
            }
        }
    }

    private fun bandHasInk(
        pixels: IntArray,
        width: Int,
        height: Int,
        startY: Int,
        stepY: Int
    ): Boolean {
        for (bit in 0 until 8) {
            val py = startY + (bit * stepY)
            if (py >= height) break
            val rowOffset = py * width
            for (x in 0 until width) {
                if (isDarkPixel(pixels[rowOffset + x])) {
                    return true
                }
            }
        }
        return false
    }

    private fun writeGraphicsBand(
        output: ByteArrayOutputStream,
        pixels: IntArray,
        width: Int,
        height: Int,
        startY: Int,
        stepY: Int
    ) {
        // Cari kolom paling kanan yang memiliki tinta agar printhead tidak bergerak sia-sia
        var rightMostX = -1
        for (x in width - 1 downTo 0) {
            var colHasInk = false
            for (bit in 0 until 8) {
                val py = startY + (bit * stepY)
                if (py < height && isDarkPixel(pixels[py * width + x])) {
                    colHasInk = true
                    break
                }
            }
            if (colHasInk) {
                rightMostX = x
                break
            }
        }

        if (rightMostX < 0) return

        val dataLength = rightMostX + 1
        val nL = dataLength and 0xFF
        val nH = (dataLength shr 8) and 0xFF

        // ESC * 1 nL nH : Mode grafis 8-pin 120 DPI presisi penuh
        output.write(byteArrayOf(0x1B, 0x2A, 0x01, nL.toByte(), nH.toByte()))

        val bandBytes = ByteArray(dataLength)
        for (x in 0 until dataLength) {
            var columnByte = 0
            for (bit in 0 until 8) {
                val py = startY + (bit * stepY)
                if (py < height && isDarkPixel(pixels[py * width + x])) {
                    columnByte = columnByte or (1 shl (7 - bit))
                }
            }
            bandBytes[x] = columnByte.toByte()
        }

        output.write(bandBytes)
        // Carriage Return (0x0D) mengembalikan kepala cetak ke posisi kiri tanpa menggulung kertas
        output.write(0x0D)
    }

    private fun writeMicroFeed(output: ByteArrayOutputStream, totalUnits: Int) {
        var remaining = totalUnits
        while (remaining > 0) {
            val step = remaining.coerceAtMost(255)
            // ESC J n : Gulung kertas maju tepat n/216 inci
            output.write(byteArrayOf(0x1B, 0x4A, step.toByte()))
            remaining -= step
        }
    }

    private fun isDarkPixel(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b)
        return luminance < 200.0
    }
}
