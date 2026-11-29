package app.sachnoi.ocr

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView

/**
 * Shown while device tests run: some ROMs (ColorOS) freeze a test process that has no visible
 * window after a few seconds, which stalls long OCR runs.
 */
class KeepForegroundActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(TextView(this).apply { text = "Sách Nói: đang chạy test OCR…" })
    }
}
