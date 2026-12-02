package com.toya.printbridge

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_CODE_PICK_PDF = 1001
    }

    private lateinit var pdfManager: PdfDocumentManager
    private lateinit var settingsRepository: PrintSettingsRepository
    private lateinit var currentSettings: PrintSettings

    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var statusTextView: TextView
    private lateinit var settingsSummaryTextView: TextView
    private lateinit var fileInfoTextView: TextView
    private lateinit var pageIndicatorTextView: TextView
    private lateinit var previewImageView: ImageView
    private lateinit var btnPrevPage: Button
    private lateinit var btnNextPage: Button
    private lateinit var btnPrintPlaceholder: Button

    private var currentPageIndex: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)

        pdfManager = PdfDocumentManager(this)
        settingsRepository = PrintSettingsRepository(this)
        currentSettings = settingsRepository.load()

        setupUserInterface()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun setupUserInterface() {
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F4F6F9"))
            setPadding(32, 32, 32, 32)
        }

        val titleTextView = TextView(this).apply {
            text = "Toya Print Bridge"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1A202C"))
        }
        rootLayout.addView(titleTextView)

        statusTextView = TextView(this).apply {
            text = "Status: Siap menerima dokumen PDF"
            textSize = 14f
            setTextColor(Color.parseColor("#2B6CB0"))
            setPadding(0, 8, 0, 12)
        }
        rootLayout.addView(statusTextView)

        val actionBarLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnSelectPdf = Button(this).apply {
            text = "Pilih File PDF"
            setOnClickListener { openSystemPdfPicker() }
        }
        actionBarLayout.addView(btnSelectPdf)

        val btnSettings = Button(this).apply {
            text = "Pengaturan Format"
            setOnClickListener {
                PrintSettingsDialog.show(this@MainActivity, settingsRepository) { updated, msg ->
                    currentSettings = updated
                    settingsSummaryTextView.text = updated.toSummaryText()
                    statusTextView.text = "Status: $msg"
                }
            }
        }
        val settingsBtnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = 16
        }
        actionBarLayout.addView(btnSettings, settingsBtnParams)

        btnPrintPlaceholder = Button(this).apply {
            text = "Cetak Faktur (Tahap C)"
            isEnabled = false
            setOnClickListener {
                statusTextView.text = "Status: Format ${currentSettings.paperWidthInch}x${currentSettings.paperHeightInch} inci siap. Lanjut ke Tahap C untuk mesin cetak USB ESC/P."
            }
        }
        val printBtnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = 16
        }
        actionBarLayout.addView(btnPrintPlaceholder, printBtnParams)
        rootLayout.addView(actionBarLayout)

        settingsSummaryTextView = TextView(this).apply {
            text = currentSettings.toSummaryText()
            textSize = 12f
            setTextColor(Color.parseColor("#1A365D"))
            setBackgroundColor(Color.parseColor("#EBF8FF"))
            setPadding(20, 14, 20, 14)
        }
        val summaryParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = 14
        }
        rootLayout.addView(settingsSummaryTextView, summaryParams)

        fileInfoTextView = TextView(this).apply {
            text = "Belum ada dokumen yang dimuat."
            textSize = 13f
            setTextColor(Color.parseColor("#4A5568"))
            setPadding(0, 14, 0, 10)
        }
        rootLayout.addView(fileInfoTextView)

        val navLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 14)
        }

        btnPrevPage = Button(this).apply {
            text = "Halaman Sebelumnya"
            isEnabled = false
            setOnClickListener {
                if (currentPageIndex > 0) {
                    loadPagePreview(currentPageIndex - 1)
                }
            }
        }
        navLayout.addView(btnPrevPage)

        pageIndicatorTextView = TextView(this).apply {
            text = "Halaman 0 / 0"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#2D3748"))
            setPadding(24, 0, 24, 0)
        }
        navLayout.addView(pageIndicatorTextView)

        btnNextPage = Button(this).apply {
            text = "Halaman Berikutnya"
            isEnabled = false
            setOnClickListener {
                if (currentPageIndex < pdfManager.pageCount - 1) {
                    loadPagePreview(currentPageIndex + 1)
                }
            }
        }
        navLayout.addView(btnNextPage)
        rootLayout.addView(navLayout)

        val previewScrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#CBD5E0"))
            setPadding(16, 16, 16, 16)
        }

        previewImageView = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        previewScrollView.addView(
            previewImageView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val scrollParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        )
        rootLayout.addView(previewScrollView, scrollParams)

        setContentView(rootLayout)
    }

    private fun openSystemPdfPicker() {
        val pickIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(pickIntent, REQUEST_CODE_PICK_PDF)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_PICK_PDF && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                loadPdfFromUri(uri)
            }
        }
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        if (incomingIntent == null) return

        val pdfUri: Uri? = when (incomingIntent.action) {
            Intent.ACTION_VIEW -> incomingIntent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    incomingIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    incomingIntent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }

        if (pdfUri != null) {
            loadPdfFromUri(pdfUri)
        }
    }

    private fun loadPdfFromUri(uri: Uri) {
        statusTextView.text = "Status: Memuat dokumen PDF..."
        btnPrevPage.isEnabled = false
        btnNextPage.isEnabled = false
        btnPrintPlaceholder.isEnabled = false

        backgroundExecutor.execute {
            val openResult = pdfManager.openPdf(uri)
            mainHandler.post {
                openResult.onSuccess { totalPages ->
                    fileInfoTextView.text = "File: ${pdfManager.currentFileName} ($totalPages halaman)"
                    statusTextView.text = "Status: PDF berhasil dimuat."
                    btnPrintPlaceholder.isEnabled = true
                    loadPagePreview(0)
                }.onFailure { error ->
                    fileInfoTextView.text = "Gagal membaca dokumen."
                    statusTextView.text = "Kesalahan: ${error.message ?: "Format file tidak didukung"}"
                    previewImageView.visibility = View.GONE
                    pageIndicatorTextView.text = "Halaman 0 / 0"
                }
            }
        }
    }

    private fun loadPagePreview(pageIndex: Int) {
        statusTextView.text = "Status: Merender halaman ${pageIndex + 1}..."
        btnPrevPage.isEnabled = false
        btnNextPage.isEnabled = false

        backgroundExecutor.execute {
            val bitmap = pdfManager.renderPage(pageIndex)
            mainHandler.post {
                if (bitmap != null) {
                    currentPageIndex = pageIndex
                    previewImageView.setImageBitmap(bitmap)
                    previewImageView.visibility = View.VISIBLE
                    pageIndicatorTextView.text = "Halaman ${currentPageIndex + 1} / ${pdfManager.pageCount}"
                    statusTextView.text = "Status: Pratinjau siap"
                } else {
                    statusTextView.text = "Kesalahan: Gagal merender halaman ${pageIndex + 1}."
                }
                updateNavigationButtons()
            }
        }
    }

    private fun updateNavigationButtons() {
        val total = pdfManager.pageCount
        btnPrevPage.isEnabled = total > 0 && currentPageIndex > 0
        btnNextPage.isEnabled = total > 0 && currentPageIndex < total - 1
    }

    override fun onDestroy() {
        super.onDestroy()
        pdfManager.close()
        backgroundExecutor.shutdown()
    }
}
