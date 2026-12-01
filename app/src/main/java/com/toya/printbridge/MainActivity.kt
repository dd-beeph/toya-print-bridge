package com.toya.printbridge

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.widget.TextView
import android.widget.LinearLayout
import android.view.Gravity

class MainActivity : Activity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(40, 40, 40, 40)

        val title = TextView(this)
        title.text = "Toya Print Bridge"
        title.textSize = 26f
        title.gravity = Gravity.CENTER

        statusText = TextView(this)
        statusText.textSize = 18f
        statusText.gravity = Gravity.CENTER
        statusText.setPadding(0, 40, 0, 0)

        layout.addView(title)
        layout.addView(statusText)

        setContentView(layout)

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND ->
                intent.getParcelableExtra(Intent.EXTRA_STREAM)

            Intent.ACTION_VIEW ->
                intent.data

            else -> null
        }

        statusText.text = if (uri != null) {
            "PDF diterima\n\n$uri"
        } else {
            "Siap menerima dokumen PDF"
        }
    }
}
