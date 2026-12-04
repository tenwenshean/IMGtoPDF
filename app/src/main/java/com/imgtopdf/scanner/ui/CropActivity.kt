package com.imgtopdf.scanner.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.imgtopdf.scanner.data.DocumentSession
import com.imgtopdf.scanner.data.ScanPage
import com.imgtopdf.scanner.databinding.ActivityCropBinding
import com.imgtopdf.scanner.imaging.BitmapIO
import com.imgtopdf.scanner.imaging.Quad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CropActivity : AppCompatActivity() {

    private lateinit var b: ActivityCropBinding
    private lateinit var page: ScanPage
    private var displayScale = 1f
    private var fromCamera = false
    private var showingFull = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCropBinding.inflate(layoutInflater)
        setContentView(b.root)
        page = DocumentSession.find(intent.getStringExtra(EXTRA_ID)) ?: run { finish(); return }
        fromCamera = intent.getBooleanExtra(EXTRA_FROM_CAMERA, false)

        b.btnCancel.text = if (fromCamera) "Retake" else "Cancel"
        b.btnCancel.setOnClickListener {
            if (DocumentSession.isDraft(page.id)) DocumentSession.discardDraft(page.id)
            finish()
        }
        b.btnAutoFull.setOnClickListener { toggleAutoFull() }
        b.btnNext.setOnClickListener {
            if (!b.cropView.isValid()) {
                Toast.makeText(this, "The corners must form a convex shape", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            page.quad = Quad.scaled(b.cropView.getQuad(), 1f / displayScale)
            startActivity(ReviewActivity.intent(this, page.id, fromCamera))
            finish()
        }
        if (page.autoQuad == null) {
            b.btnAutoFull.text = "Full page"
            Toast.makeText(this, "Edges not found – adjust the corners", Toast.LENGTH_SHORT).show()
        }

        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { BitmapIO.decodeFile(this@CropActivity, page.sourcePath, 1600) }
            displayScale = bmp.width.toFloat() / page.srcWidth
            b.cropView.setImage(bmp, Quad.scaled(page.quad, displayScale))
            b.progress.visibility = View.GONE
        }
    }

    private fun toggleAutoFull() {
        val auto = page.autoQuad
        showingFull = !showingFull || auto == null
        val q = if (showingFull) Quad.full(page.srcWidth, page.srcHeight) else auto!!
        b.cropView.setQuad(Quad.scaled(q, displayScale))
        b.btnAutoFull.text = if (showingFull && auto != null) "Auto detect" else "Full page"
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_FROM_CAMERA = "fromCamera"
        fun intent(ctx: Context, id: String, fromCamera: Boolean) =
            Intent(ctx, CropActivity::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_FROM_CAMERA, fromCamera)
    }
}
