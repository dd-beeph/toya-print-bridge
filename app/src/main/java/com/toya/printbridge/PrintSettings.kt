package com.toya.printbridge

import android.content.Context

enum class PrintQuality(val label: String) {
    DRAFT("Cepat / Draft (120x72 DPI - 1x Ketukan)"),
    STANDARD("Standar 3-Ply (120x144 DPI - Rapat)"),
    HIGH("Ekstra Pekat 3-Ply (Ketukan Ganda / Double-Strike)");

    companion object {
        fun fromName(name: String?): PrintQuality {
            return entries.find { it.name == name } ?: STANDARD
        }
    }
}

enum class InkThickness(val label: String, val luminanceThreshold: Double, val thickenHorizontal: Boolean) {
    NORMAL("Normal (Sesuai PDF Asli)", 195.0, false),
    BOLD("Tebal (Perjelas Huruf Tipis 3-Ply)", 225.0, false),
    EXTRA_BOLD("Sangat Pekat (Penebalan + Kontras Tinggi)", 235.0, true);

    companion object {
        fun fromName(name: String?): InkThickness {
            return entries.find { it.name == name } ?: BOLD
        }
    }
}

enum class LineSpacingMode(val label: String) {
    ONE_SIXTH("Standar (1/6 inci)"),
    ONE_EIGHTH("Rapat (1/8 inci)"),
    GRAPHICS_24_216("Presisi Grafis (24/216 inci)");

    companion object {
        fun fromName(name: String?): LineSpacingMode {
            return entries.find { it.name == name } ?: ONE_SIXTH
        }
    }
}

enum class PaperFeedMode(val label: String) {
    FORM_FEED("Maju Tepat ke Halaman Berikutnya (Form Feed)"),
    TEAR_OFF("Maju ke Posisi Pisau Sobek (Tear-Off)"),
    NONE("Tetap di Posisi Baris Terakhir");

    companion object {
        fun fromName(name: String?): PaperFeedMode {
            return entries.find { it.name == name } ?: FORM_FEED
        }
    }
}

data class PrintSettings(
    val paperWidthInch: Float = 9.5f,
    val paperHeightInch: Float = 5.5f,
    val pageLengthInch: Float = 5.5f,
    val marginLeftMm: Float = 5.0f,
    val marginTopMm: Float = 5.0f,
    val offsetHorizontalMm: Float = 0.0f,
    val offsetVerticalMm: Float = 0.0f,
    val copies: Int = 1,
    val printQuality: PrintQuality = PrintQuality.STANDARD,
    val inkThickness: InkThickness = InkThickness.BOLD,
    val lineSpacing: LineSpacingMode = LineSpacingMode.ONE_SIXTH,
    val paperFeedMode: PaperFeedMode = PaperFeedMode.FORM_FEED
) {
    fun toSummaryText(): String {
        return "Kertas: ${formatNum(paperWidthInch)} x ${formatNum(paperHeightInch)} inci (Panjang: ${formatNum(pageLengthInch)} inci) | " +
            "Margin Kiri/Atas: ${formatNum(marginLeftMm)}/${formatNum(marginTopMm)} mm | " +
            "Geser H/V: ${formatSignedNum(offsetHorizontalMm)}/${formatSignedNum(offsetVerticalMm)} mm | " +
            "Cetak: ${copies}x | ${printQuality.label} | Tinta: ${inkThickness.label}"
    }

    private fun formatNum(value: Float): String {
        return if (value % 1.0f == 0f) value.toInt().toString() else value.toString()
    }

    private fun formatSignedNum(value: Float): String {
        val base = formatNum(value)
        return if (value > 0f) "+$base" else base
    }
}

class PrintSettingsRepository(context: Context) {

    companion object {
        private const val PREFS_NAME = "toya_print_bridge_settings"
        private const val KEY_PAPER_WIDTH = "paper_width_inch"
        private const val KEY_PAPER_HEIGHT = "paper_height_inch"
        private const val KEY_PAGE_LENGTH = "page_length_inch"
        private const val KEY_MARGIN_LEFT = "margin_left_mm"
        private const val KEY_MARGIN_TOP = "margin_top_mm"
        private const val KEY_OFFSET_H = "offset_horizontal_mm"
        private const val KEY_OFFSET_V = "offset_vertical_mm"
        private const val KEY_COPIES = "copies"
        private const val KEY_QUALITY = "print_quality"
        private const val KEY_INK_THICKNESS = "ink_thickness"
        private const val KEY_LINE_SPACING = "line_spacing"
        private const val KEY_PAPER_FEED = "paper_feed"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): PrintSettings {
        return PrintSettings(
            paperWidthInch = prefs.getFloat(KEY_PAPER_WIDTH, 9.5f),
            paperHeightInch = prefs.getFloat(KEY_PAPER_HEIGHT, 5.5f),
            pageLengthInch = prefs.getFloat(KEY_PAGE_LENGTH, 5.5f),
            marginLeftMm = prefs.getFloat(KEY_MARGIN_LEFT, 5.0f),
            marginTopMm = prefs.getFloat(KEY_MARGIN_TOP, 5.0f),
            offsetHorizontalMm = prefs.getFloat(KEY_OFFSET_H, 0.0f),
            offsetVerticalMm = prefs.getFloat(KEY_OFFSET_V, 0.0f),
            copies = prefs.getInt(KEY_COPIES, 1).coerceIn(1, 10),
            printQuality = PrintQuality.fromName(prefs.getString(KEY_QUALITY, null)),
            inkThickness = InkThickness.fromName(prefs.getString(KEY_INK_THICKNESS, null)),
            lineSpacing = LineSpacingMode.fromName(prefs.getString(KEY_LINE_SPACING, null)),
            paperFeedMode = PaperFeedMode.fromName(prefs.getString(KEY_PAPER_FEED, null))
        )
    }

    fun save(settings: PrintSettings) {
        prefs.edit()
            .putFloat(KEY_PAPER_WIDTH, settings.paperWidthInch)
            .putFloat(KEY_PAPER_HEIGHT, settings.paperHeightInch)
            .putFloat(KEY_PAGE_LENGTH, settings.pageLengthInch)
            .putFloat(KEY_MARGIN_LEFT, settings.marginLeftMm)
            .putFloat(KEY_MARGIN_TOP, settings.marginTopMm)
            .putFloat(KEY_OFFSET_H, settings.offsetHorizontalMm)
            .putFloat(KEY_OFFSET_V, settings.offsetVerticalMm)
            .putInt(KEY_COPIES, settings.copies.coerceIn(1, 10))
            .putString(KEY_QUALITY, settings.printQuality.name)
            .putString(KEY_INK_THICKNESS, settings.inkThickness.name)
            .putString(KEY_LINE_SPACING, settings.lineSpacing.name)
            .putString(KEY_PAPER_FEED, settings.paperFeedMode.name)
            .apply()
    }

    fun resetToDefault(): PrintSettings {
        val defaultSettings = PrintSettings()
        save(defaultSettings)
        return defaultSettings
    }
}
