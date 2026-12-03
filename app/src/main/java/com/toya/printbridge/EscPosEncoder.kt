package com.toya.printbridge

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

object EscPosEncoder {

    // Satuan dasar vertikal Epson LX-310: 1 inci = 216 unit (1 pin = 3 unit = 1/72 inci)
    private const val UNITS_PER_INCH = 216
    private const val BAND_ADVANCE_UNITS = 24 // 8 pin x 3 unit = 24/216 inci

    fun encodeDocument(
        pageBitmaps: List<Bitmap>,
        settings: PrintSettings
    ): ByteArray {
        val output = ByteArrayOutputStream()

        // ESC @ : Reset printer ke kondisi awal
        output.write(byteArrayOf(0x1B, 0x40))

        // ESC U 1 : Mode cetak satu arah (Unidirectional) agar garis vertikal lurus presisi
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

    fun createCalibrationBitmap(settings: PrintSettings): Bitmap {
        val dpiX = 120f
        val dpiY = if (settings.printQuality == PrintQuality.DRAFT) 72f else 144f

        val effectiveWidthInch = settings.paperWidthInch.coerceAtMost(8.0f)
        val widthPx = (effectiveWidthInch * dpiX).roundToInt().coerceIn(240, 960)
        val heightPx = (settings.paperHeightInch * dpiY).roundToInt().coerceIn(144, 4320)

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val thinPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val textPaint = Paint().apply {
            color = Color.BLACK
            textSize = if (dpiY > 100f) 24f else 14f
            isFakeBoldText = true
        }

        val leftPx = ((settings.marginLeftMm + settings.offsetHorizontalMm).coerceAtLeast(0f) / 25.4f) * dpiX
        val topPx = ((settings.marginTopMm + settings.offsetVerticalMm).coerceAtLeast(0f) / 25.4f) * dpiY
        val rightPx = (widthPx - 6f).coerceAtLeast(leftPx + 40f)
        val bottomPx = (heightPx - 6f).coerceAtLeast(topPx + 40f)

        // Bingkai area cetak sesuai margin
        canvas.drawRect(leftPx, topPx, rightPx, bottomPx, borderPaint)

        // Garis silang tengah untuk cek kelurusan
        val midX = (leftPx + rightPx) / 2f
        val midY = (topPx + bottomPx) / 2f
        canvas.drawLine(leftPx, midY, rightPx, midY, thinPaint)
        canvas.drawLine(midX, topPx, midX, bottomPx, thinPaint)

        // Teks uji ketebalan untuk memeriksa tembusan kertas 3-ply
        val startTextX = leftPx + 16f
        val lineStepY = if (dpiY > 100f) 34f else 20f
        canvas.drawText("UJI KALIBRASI TOYA PRINT BRIDGE - EPSON LX-310", startTextX, topPx + lineStepY, textPaint)
        canvas.drawText("Kertas: ${settings.paperWidthInch} x ${settings.paperHeightInch} inci | Panjang: ${settings.pageLengthInch} inci", startTextX, topPx + lineStepY * 2, textPaint)
        canvas.drawText("Margin Kiri/Atas: ${settings.marginLeftMm}/${settings.marginTopMm} mm | Geser H/V: ${settings.offsetHorizontalMm}/${settings.offsetVerticalMm} mm", startTextX, topPx + lineStepY * 3, textPaint)
        canvas.drawText("Uji Keterbacaan 3-Ply: 0123456789 Rp 12.500.000,- ABCDEFGHIJKLMNOPQRSTUVWXYZ", startTextX, topPx + lineStepY * 4, textPaint)
        canvas.drawText("BATAS BAWAH HALAMAN (PERIKSA JARAK KE GARIS SOBEKAN)", startTextX, (bottomPx - 12f).coerceAtLeast(topPx + lineStepY * 5), textPaint)

        return bitmap
    }

    private fun encodeSinglePage(
        output: ByteArrayOutputStream,
        bitmap: Bitmap,
        settings: PrintSettings
    ) {
        val width = bitmap.width
        val height = bitmap.height
        val rawPixels = IntArray(width * height)
        bitmap.getPixels(rawPixels, 0, width, 0, 0, width, height)

        val darkMap = buildDarkPixelMap(rawPixels, width, height, settings.inkThickness)

        val isDraft = settings.printQuality == PrintQuality.DRAFT
        val isDoubleStrike = settings.printQuality == PrintQuality.HIGH
        val verticalStepPx = if (isDraft) 1 else 2
        val bandPixelHeight = 8 * verticalStepPx

        val targetPageUnits = (settings.pageLengthInch * UNITS_PER_INCH).roundToInt().coerceAtLeast(24)
        var unitsAdvanced = 0
        var y = 0

        while (y < height) {
            // Hentikan rendering jika sudah mencapai batas fisik panjang halaman agar tidak meluber
            if (settings.paperFeedMode != PaperFeedMode.NONE && unitsAdvanced >= targetPageUnits) {
                break
            }

            if (isDraft) {
                if (bandHasInk(darkMap, width, height, y, 1)) {
                    writeGraphicsBand(output, darkMap, width, height, y, 1)
                }
                val stepUnits = calculateSafeAdvance(unitsAdvanced, targetPageUnits, BAND_ADVANCE_UNITS, settings.paperFeedMode)
                if (stepUnits > 0) {
                    writeMicroFeed(output, stepUnits)
                    unitsAdvanced += stepUnits
                }
            } else {
                // Mode Standar (120x144 DPI) dan Mode Ekstra Pekat 3-Ply (Double-Strike)
                val hasInkPass1 = bandHasInk(darkMap, width, height, y, 2)
                val hasInkPass2 = bandHasInk(darkMap, width, height, y + 1, 2)

                if (hasInkPass1) {
                    writeGraphicsBand(output, darkMap, width, height, y, 2)
                    if (isDoubleStrike) {
                        // Ketukan kedua tepat di posisi yang sama untuk menembus lembar karbon ke-3
                        writeGraphicsBand(output, darkMap, width, height, y, 2)
                    }
                }

                val microStep1 = calculateSafeAdvance(unitsAdvanced, targetPageUnits, 1, settings.paperFeedMode)
                if (microStep1 > 0) {
                    writeMicroFeed(output, microStep1)
                    unitsAdvanced += microStep1
                }

                if (hasInkPass2) {
                    writeGraphicsBand(output, darkMap, width, height, y + 1, 2)
                    if (isDoubleStrike) {
                        writeGraphicsBand(output, darkMap, width, height, y + 1, 2)
                    }
                }

                val remainingBandUnits = BAND_ADVANCE_UNITS - microStep1
                val microStep2 = calculateSafeAdvance(unitsAdvanced, targetPageUnits, remainingBandUnits, settings.paperFeedMode)
                if (microStep2 > 0) {
                    writeMicroFeed(output, microStep2)
                    unitsAdvanced += microStep2
                }
            }

            y += bandPixelHeight
        }

        // Atur sisa tarikan kertas agar berhenti presisi di garis sobekan 5,5 inci
        when (settings.paperFeedMode) {
            PaperFeedMode.FORM_FEED -> {
                val remaining = targetPageUnits - unitsAdvanced
                if (remaining > 0) {
                    writeMicroFeed(output, remaining)
                }
            }
            PaperFeedMode.TEAR_OFF -> {
                val remainingToEnd = (targetPageUnits - unitsAdvanced).coerceAtLeast(0)
                // Tambahan ~0,85 inci (184 unit) menuju posisi pisau sobek Epson LX-310
                writeMicroFeed(output, remainingToEnd + 184)
            }
            PaperFeedMode.NONE -> {
                // Berhenti tepat di baris terakhir yang dicetak
            }
        }
    }

    private fun calculateSafeAdvance(
        currentUnits: Int,
        targetUnits: Int,
        desiredAdvance: Int,
        feedMode: PaperFeedMode
    ): Int {
        if (feedMode == PaperFeedMode.NONE) return desiredAdvance
        val remaining = targetUnits - currentUnits
        return remaining.coerceIn(0, desiredAdvance)
    }

    private fun buildDarkPixelMap(
        pixels: IntArray,
        width: Int,
        height: Int,
        thickness: InkThickness
    ): BooleanArray {
        val threshold = thickness.luminanceThreshold
        val baseMap = BooleanArray(width * height)

        for (i in pixels.indices) {
            val c = pixels[i]
            val luminance = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
            baseMap[i] = luminance < threshold
        }

        if (!thickness.thickenHorizontal) {
            return baseMap
        }

        // Penebalan horizontal 1 piksel untuk memperkuat garis & teks tipis pada rangkap 3-ply
        val thickened = baseMap.copyOf()
        for (row in 0 until height) {
            val offset = row * width
            for (x in 0 until width - 1) {
                if (baseMap[offset + x]) {
                    thickened[offset + x + 1] = true
                }
            }
        }
        return thickened
    }

    private fun bandHasInk(
        darkMap: BooleanArray,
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
                if (darkMap[rowOffset + x]) {
                    return true
                }
            }
        }
        return false
    }

    private fun writeGraphicsBand(
        output: ByteArrayOutputStream,
        darkMap: BooleanArray,
        width: Int,
        height: Int,
        startY: Int,
        stepY: Int
    ) {
        var rightMostX = -1
        for (x in width - 1 downTo 0) {
            var colHasInk = false
            for (bit in 0 until 8) {
                val py = startY + (bit * stepY)
                if (py < height && darkMap[py * width + x]) {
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
                if (py < height && darkMap[py * width + x]) {
                    columnByte = columnByte or (1 shl (7 - bit))
                }
            }
            bandBytes[x] = columnByte.toByte()
        }

        output.write(bandBytes)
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
}
