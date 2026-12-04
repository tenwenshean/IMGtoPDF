package com.imgtopdf.scanner.ui

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.imgtopdf.scanner.R
import com.imgtopdf.scanner.data.DocumentSession
import com.imgtopdf.scanner.data.PageStore
import com.imgtopdf.scanner.data.ScanPage
import com.imgtopdf.scanner.databinding.ActivityMainBinding
import com.imgtopdf.scanner.imaging.BitmapIO
import com.imgtopdf.scanner.ocr.OcrEngine
import com.imgtopdf.scanner.pdf.PdfBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var adapter: PagesAdapter

    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) importUris(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.toolbar.inflateMenu(R.menu.main_menu)
        b.toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_clear -> confirmClear()
                R.id.action_about -> showAbout()
            }
            true
        }
        adapter = PagesAdapter(
            onClick = { p -> startActivity(CropActivity.intent(this, p.id, fromCamera = false)) },
            onLongClick = { p -> pageMenu(p) },
        )
        b.recycler.layoutManager = GridLayoutManager(this, 2)
        b.recycler.adapter = adapter

        b.btnScan.setOnClickListener { startActivity(Intent(this, CameraActivity::class.java)) }
        b.btnImport.setOnClickListener {
            pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        b.btnExport.setOnClickListener { exportDialog() }
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val pages = DocumentSession.pages.toList()
        adapter.submit(pages)
        b.empty.visibility = if (pages.isEmpty()) View.VISIBLE else View.GONE
        b.btnExport.isEnabled = pages.isNotEmpty()
        b.toolbar.subtitle = if (pages.size == 1) "1 page" else "${pages.size} pages"
    }

    private fun setBusy(text: String?) {
        b.busy.visibility = if (text != null) View.VISIBLE else View.GONE
        text?.let { b.busyText.text = it }
    }

    private fun importUris(uris: List<Uri>) {
        lifecycleScope.launch {
            var failed = 0
            uris.forEachIndexed { i, uri ->
                setBusy("Processing image ${i + 1} of ${uris.size}…\nDetect · unblur · clean · OCR")
                try {
                    val page = withContext(Dispatchers.Default) {
                        val p = PageStore.createDraft(this@MainActivity, uri)
                        PageStore.autoProcess(this@MainActivity, p)
                        p
                    }
                    DocumentSession.commit(page)
                    refresh()
                } catch (e: Exception) { failed++ }
            }
            setBusy(null)
            Toast.makeText(this@MainActivity, "Imported ${uris.size - failed} page(s). Tap a page to adjust its crop.", Toast.LENGTH_LONG).show()
        }
    }

    private fun pageMenu(p: ScanPage) {
        val idx = DocumentSession.pages.indexOf(p)
        MaterialAlertDialogBuilder(this)
            .setTitle("Page ${idx + 1}")
            .setItems(arrayOf("Edit crop & filters", "Move earlier", "Move later", "Delete")) { _, which ->
                when (which) {
                    0 -> startActivity(CropActivity.intent(this, p.id, false))
                    1 -> if (idx > 0) { DocumentSession.pages.removeAt(idx); DocumentSession.pages.add(idx - 1, p) }
                    2 -> if (idx < DocumentSession.pages.size - 1) { DocumentSession.pages.removeAt(idx); DocumentSession.pages.add(idx + 1, p) }
                    3 -> DocumentSession.pages.remove(p)
                }
                refresh()
            }.show()
    }

    private fun confirmClear() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Clear all pages?")
            .setPositiveButton("Clear") { _, _ -> DocumentSession.pages.clear(); refresh() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showAbout() {
        MaterialAlertDialogBuilder(this)
            .setTitle("How it works")
            .setMessage(
                "• Live edge detection (OpenCV) draws the document box\n" +
                "• You fine-tune the 4 corners after capture\n" +
                "• Perspective correction flattens the page\n" +
                "• Blur is measured and removed with Richardson–Lucy deconvolution\n" +
                "• Shadows/uneven light are removed for a clean, printed look\n" +
                "• Google ML Kit's pre-trained on-device OCR model reads the text\n" +
                "• PDF gets an invisible text layer, so it is searchable and copyable"
            )
            .setPositiveButton("OK", null).show()
    }

    private fun exportDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val name = EditText(this).apply {
            setText("Scan_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()))
        }
        val searchable = CheckBox(this).apply { text = "Searchable text layer (OCR)"; isChecked = true }
        val digital = CheckBox(this).apply { text = "Digital re-typeset (text only, experimental)" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(name); addView(searchable); addView(digital)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Export PDF")
            .setView(box)
            .setPositiveButton("Export") { _, _ ->
                val n = name.text.toString().trim().ifEmpty { "Scan" }.replace(Regex("[^A-Za-z0-9 _.-]"), "_")
                export(n, PdfBuilder.Options(searchable.isChecked, digital.isChecked))
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun export(name: String, opt: PdfBuilder.Options) {
        val pages = DocumentSession.pages.toList()
        lifecycleScope.launch {
            try {
                if (opt.searchable || opt.digital) {
                    pages.forEachIndexed { i, p ->
                        if (p.ocrLines == null && p.processedPath != null) {
                            setBusy("OCR page ${i + 1} of ${pages.size}…")
                            val bmp = withContext(Dispatchers.IO) { BitmapIO.decodeFile(this@MainActivity, p.processedPath!!, 4000) }
                            p.ocrLines = try { OcrEngine.recognize(bmp) } catch (e: Exception) { null }
                        }
                    }
                }
                setBusy("Writing PDF…")
                val file = withContext(Dispatchers.IO) {
                    val dir = File(getExternalFilesDir(null), "PDF").apply { mkdirs() }
                    val f = File(dir, "$name.pdf")
                    f.outputStream().use { PdfBuilder.write(pages, it, opt) }
                    f
                }
                val publicPath = withContext(Dispatchers.IO) { copyToDownloads(file) }
                setBusy(null)
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("PDF ready")
                    .setMessage("${file.name} · ${pages.size} page(s) · ${file.length() / 1024} KB" + (publicPath?.let { "\n\nSaved to $it" } ?: ""))
                    .setPositiveButton("Open") { _, _ ->
                        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try { startActivity(i) } catch (e: Exception) { Toast.makeText(this@MainActivity, "No PDF viewer installed", Toast.LENGTH_LONG).show() }
                    }
                    .setNeutralButton("Share") { _, _ ->
                        val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(i, "Share PDF"))
                    }
                    .setNegativeButton("Close", null).show()
            } catch (e: Exception) {
                setBusy(null)
                Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Android 10+: also place a copy in Downloads/IMGtoPDF (no storage permission needed). */
    private fun copyToDownloads(file: File): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/IMGtoPDF")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            "Downloads/IMGtoPDF/${file.name}"
        } catch (e: Exception) { null }
    }
}
