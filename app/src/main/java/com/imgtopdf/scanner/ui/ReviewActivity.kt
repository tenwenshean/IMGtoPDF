package com.imgtopdf.scanner.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.imgtopdf.scanner.data.DocumentSession
import com.imgtopdf.scanner.data.FilterMode
import com.imgtopdf.scanner.data.PageStore
import com.imgtopdf.scanner.data.ScanPage
import com.imgtopdf.scanner.databinding.ActivityReviewBinding
import com.imgtopdf.scanner.imaging.BitmapIO
import com.imgtopdf.scanner.imaging.DocProcessor
import com.imgtopdf.scanner.ocr.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** Shows the cleaned page; lets the user switch filter, unblur, rotate, read OCR text and save. */
class ReviewActivity : AppCompatActivity() {

    private lateinit var b: ActivityReviewBinding
    private lateinit var page: ScanPage
    private var fromCamera = false
    private var source: Bitmap? = null
    private var prepared: DocProcessor.Prepared? = null
    private var preparedDeblur: Boolean? = null
    private var result: Bitmap? = null
    private val lock = Mutex()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityReviewBinding.inflate(layoutInflater)
        setContentView(b.root)
        page = DocumentSession.find(intent.getStringExtra(EXTRA_ID)) ?: run { finish(); return }
        fromCamera = intent.getBooleanExtra(EXTRA_FROM_CAMERA, false)

        for (mode in FilterMode.values()) {
            val chip = Chip(this).apply {
                setChipDrawable(ChipDrawable.createFromAttributes(context, null, 0, com.google.android.material.R.style.Widget_Material3_Chip_Filter))
                text = mode.label
                id = View.generateViewId()
                tag = mode
                isChecked = mode == page.filter
            }
            b.filters.addView(chip)
        }
        b.filters.setOnCheckedStateChangeListener { group, ids ->
            val mode = ids.firstOrNull()?.let { group.findViewById<Chip>(it)?.tag as? FilterMode } ?: return@setOnCheckedStateChangeListener
            if (mode != page.filter) { page.filter = mode; render() }
        }
        b.deblurSwitch.isChecked = page.deblur
        b.deblurSwitch.setOnCheckedChangeListener { _, on -> page.deblur = on; render() }
        b.btnRotate.setOnClickListener { page.rotation = (page.rotation + 90) % 360; render() }
        b.btnCrop.setOnClickListener {
            startActivity(CropActivity.intent(this, page.id, fromCamera)); finish()
        }
        b.btnText.setOnClickListener { showText() }
        b.btnSaveNext.visibility = if (fromCamera) View.VISIBLE else View.GONE
        b.btnSaveNext.setOnClickListener { save(scanNext = true) }
        b.btnSave.text = if (fromCamera) "Save + finish" else "Save"
        b.btnSave.setOnClickListener { save(scanNext = false) }

        render()
    }

    override fun onDestroy() {
        super.onDestroy()
        prepared?.release()
    }

    private fun setBusy(text: String?) {
        b.busy.visibility = if (text != null) View.VISIBLE else View.GONE
        text?.let { b.busyText.text = it }
        listOf(b.btnSave, b.btnSaveNext, b.btnRotate, b.btnCrop, b.btnText, b.deblurSwitch).forEach { it.isEnabled = text == null }
        for (i in 0 until b.filters.childCount) b.filters.getChildAt(i).isEnabled = text == null
    }

    private fun render() {
        lifecycleScope.launch {
            lock.withLock {
                setBusy(if (prepared == null || preparedDeblur != page.deblur) (if (page.deblur) "Unblurring & enhancing…" else "Enhancing…") else "Applying filter…")
                val t0 = System.currentTimeMillis()
                val bmp = withContext(Dispatchers.Default) {
                    if (source == null) source = BitmapIO.decodeFile(this@ReviewActivity, page.sourcePath, PageStore.SOURCE_MAX_SIDE)
                    if (prepared == null || preparedDeblur != page.deblur) {
                        prepared?.release()
                        prepared = DocProcessor.prepare(source!!, page.quad, page.deblur)
                        preparedDeblur = page.deblur
                    }
                    DocProcessor.applyFilter(prepared!!.rgb, page.filter, page.rotation)
                }
                result = bmp
                b.image.setImageBitmap(bmp)
                val p = prepared!!
                val blurLabel = when {
                    p.blurScore < 90 -> "very blurry"
                    p.blurScore < 180 -> "slightly blurry"
                    else -> "sharp"
                }
                b.status.text = String.format(
                    Locale.US, "Capture: %s (score %.0f)%s · %d×%d px · %d ms",
                    blurLabel, p.blurScore,
                    if (page.deblur) String.format(Locale.US, " · unblurred σ=%.1f", p.deblurSigma) else "",
                    bmp.width, bmp.height, System.currentTimeMillis() - t0,
                )
                setBusy(null)
            }
        }
    }

    private fun showText() {
        val bmp = result ?: return
        lifecycleScope.launch {
            setBusy("Reading text (OCR)…")
            val text = try { OcrEngine.plainText(OcrEngine.recognize(bmp)) } catch (e: Exception) { "OCR failed: ${e.message}" }
            setBusy(null)
            MaterialAlertDialogBuilder(this@ReviewActivity)
                .setTitle("Recognized text")
                .setMessage(text.ifBlank { "(no text found)" })
                .setPositiveButton("Copy") { _, _ ->
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("scan", text))
                    Toast.makeText(this@ReviewActivity, "Copied", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private fun save(scanNext: Boolean) {
        val bmp = result ?: return
        lifecycleScope.launch {
            setBusy("Saving + OCR…")
            withContext(Dispatchers.IO) { PageStore.saveResult(this@ReviewActivity, page, bmp, prepared?.blurScore ?: 0.0) }
            DocumentSession.commit(page)
            if (scanNext) finish() // camera is underneath
            else {
                startActivity(Intent(this@ReviewActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_FROM_CAMERA = "fromCamera"
        fun intent(ctx: Context, id: String, fromCamera: Boolean) =
            Intent(ctx, ReviewActivity::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_FROM_CAMERA, fromCamera)
    }
}
