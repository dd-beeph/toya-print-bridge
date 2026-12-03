package com.toya.printbridge

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

object PrintSettingsDialog {

    fun show(
        context: Context,
        repository: PrintSettingsRepository,
        onSaved: (PrintSettings, String) -> Unit,
        onTestCalibration: (PrintSettings) -> Unit
    ) {
        val current = repository.load()

        val scrollView = ScrollView(context).apply {
            setPadding(36, 24, 36, 16)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView.addView(container)

        fun addSectionHeader(title: String) {
            val header = TextView(context).apply {
                text = title
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1A365D"))
                setPadding(0, 20, 0, 8)
            }
            container.addView(header)
        }

        fun addNumberInput(
            label: String,
            initialValue: String,
            allowNegative: Boolean = false,
            isInteger: Boolean = false
        ): EditText {
            val labelView = TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(Color.parseColor("#2D3748"))
                setPadding(0, 8, 0, 4)
            }
            container.addView(labelView)

            val editText = EditText(context).apply {
                setText(initialValue)
                textSize = 14f
                inputType = when {
                    isInteger -> InputType.TYPE_CLASS_NUMBER
                    allowNegative -> InputType.TYPE_CLASS_NUMBER or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL or
                        InputType.TYPE_NUMBER_FLAG_SIGNED
                    else -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                }
            }
            container.addView(editText)
            return editText
        }

        fun addSpinnerInput(
            label: String,
            options: List<String>,
            selectedIndex: Int
        ): Spinner {
            val labelView = TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(Color.parseColor("#2D3748"))
                setPadding(0, 12, 0, 4)
            }
            container.addView(labelView)

            val spinner = Spinner(context)
            val adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_item,
                options
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            spinner.adapter = adapter
            spinner.setSelection(selectedIndex.coerceIn(0, options.lastIndex))
            container.addView(spinner)
            return spinner
        }

        addSectionHeader("1. Ukuran Kertas & Halaman (Inci)")
        val inputWidth = addNumberInput(
            "Lebar Kertas (inci) — Standar Continuous Form: 9.5",
            current.paperWidthInch.toString()
        )
        val inputHeight = addNumberInput(
            "Tinggi Kertas (inci) — Standar Faktur 1/2 Kuarto: 5.5",
            current.paperHeightInch.toString()
        )
        val inputPageLength = addNumberInput(
            "Panjang Halaman / Form Length (inci)",
            current.pageLengthInch.toString()
        )

        addSectionHeader("2. Margin & Kalibrasi Posisi (Milimeter)")
        val inputMarginLeft = addNumberInput(
            "Margin Kiri (mm)",
            current.marginLeftMm.toString()
        )
        val inputMarginTop = addNumberInput(
            "Margin Atas (mm)",
            current.marginTopMm.toString()
        )
        val inputOffsetH = addNumberInput(
            "Geser Posisi Horizontal (mm, bisa minus - / plus +)",
            current.offsetHorizontalMm.toString(),
            allowNegative = true
        )
        val inputOffsetV = addNumberInput(
            "Geser Posisi Vertikal (mm, bisa minus - / plus +)",
            current.offsetVerticalMm.toString(),
            allowNegative = true
        )

        addSectionHeader("3. Optimasi Rangkap 3-Ply & Tarikan Kertas")
        val inputCopies = addNumberInput(
            "Jumlah Cetak Ulang (Set) — Isi 1 jika memakai kertas 3-ply karbon",
            current.copies.toString(),
            isInteger = true
        )

        val qualityOptions = PrintQuality.entries.map { it.label }
        val spinnerQuality = addSpinnerInput(
            "Mode Ketukan Jarum (Kualitas Cetak)",
            qualityOptions,
            PrintQuality.entries.indexOf(current.printQuality)
        )

        val thicknessOptions = InkThickness.entries.map { it.label }
        val spinnerThickness = addSpinnerInput(
            "Ketebalan Huruf & Garis (Kontras Tinta 3-Ply)",
            thicknessOptions,
            InkThickness.entries.indexOf(current.inkThickness)
        )

        val spacingOptions = LineSpacingMode.entries.map { it.label }
        val spinnerSpacing = addSpinnerInput(
            "Jarak Baris (Line Spacing)",
            spacingOptions,
            LineSpacingMode.entries.indexOf(current.lineSpacing)
        )

        val feedOptions = PaperFeedMode.entries.map { it.label }
        val spinnerFeed = addSpinnerInput(
            "Perilaku Kertas Setelah Cetak (Paper Feed)",
            feedOptions,
            PaperFeedMode.entries.indexOf(current.paperFeedMode)
        )

        fun buildSettingsFromInputs(): PrintSettings {
            return PrintSettings(
                paperWidthInch = parseFloatSafe(inputWidth.text.toString(), current.paperWidthInch)
                    .coerceIn(1.0f, 20.0f),
                paperHeightInch = parseFloatSafe(inputHeight.text.toString(), current.paperHeightInch)
                    .coerceIn(1.0f, 30.0f),
                pageLengthInch = parseFloatSafe(inputPageLength.text.toString(), current.pageLengthInch)
                    .coerceIn(1.0f, 30.0f),
                marginLeftMm = parseFloatSafe(inputMarginLeft.text.toString(), current.marginLeftMm)
                    .coerceIn(0.0f, 100.0f),
                marginTopMm = parseFloatSafe(inputMarginTop.text.toString(), current.marginTopMm)
                    .coerceIn(0.0f, 100.0f),
                offsetHorizontalMm = parseFloatSafe(inputOffsetH.text.toString(), current.offsetHorizontalMm)
                    .coerceIn(-50.0f, 50.0f),
                offsetVerticalMm = parseFloatSafe(inputOffsetV.text.toString(), current.offsetVerticalMm)
                    .coerceIn(-50.0f, 50.0f),
                copies = parseIntSafe(inputCopies.text.toString(), current.copies)
                    .coerceIn(1, 10),
                printQuality = PrintQuality.entries[spinnerQuality.selectedItemPosition],
                inkThickness = InkThickness.entries[spinnerThickness.selectedItemPosition],
                lineSpacing = LineSpacingMode.entries[spinnerSpacing.selectedItemPosition],
                paperFeedMode = PaperFeedMode.entries[spinnerFeed.selectedItemPosition]
            )
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle("Pengaturan Format & Kalibrasi 3-Ply")
            .setView(scrollView)
            .setPositiveButton("Simpan Pengaturan") { _, _ ->
                val updated = buildSettingsFromInputs()
                repository.save(updated)
                onSaved(updated, "Pengaturan format & kalibrasi 3-ply berhasil disimpan.")
            }
            .setNeutralButton("Reset Default") { _, _ ->
                val reset = repository.resetToDefault()
                onSaved(reset, "Pengaturan dikembalikan ke standar 9,5 x 5,5 inci.")
            }
            .setNegativeButton("Batal", null)
            .create()

        val btnTestPrint = Button(context).apply {
            text = "Simpan & Cetak Pola Kalibrasi (1 Lembar Uji)"
            setOnClickListener {
                val updated = buildSettingsFromInputs()
                repository.save(updated)
                onSaved(updated, "Menjalankan cetak pola kalibrasi...")
                dialog.dismiss()
                onTestCalibration(updated)
            }
        }
        val testBtnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = 24
        }
        container.addView(btnTestPrint, testBtnParams)

        dialog.show()
    }

    private fun parseFloatSafe(raw: String, fallback: Float): Float {
        val normalized = raw.trim().replace(',', '.')
        return normalized.toFloatOrNull() ?: fallback
    }

    private fun parseIntSafe(raw: String, fallback: Int): Int {
        return raw.trim().toIntOrNull() ?: fallback
    }
}
