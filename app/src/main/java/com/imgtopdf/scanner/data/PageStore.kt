package com.imgtopdf.scanner.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.imgtopdf.scanner.imaging.BitmapIO
import com.imgtopdf.scanner.imaging.DocProcessor
import com.imgtopdf.scanner.imaging.Quad
import com.imgtopdf.scanner.ocr.OcrEngine
import java.io.File

object PageStore {
    const val SOURCE_MAX_SIDE = 3000

    /** Imports an image (camera file or gallery uri) as a new draft page with auto-detected corners. */
    fun createDraft(ctx: Context, uri: Uri): ScanPage {
        val bmp = BitmapIO.decode(ctx, uri, SOURCE_MAX_SIDE)
        val id = java.util.UUID.randomUUID().toString()
        val file = File(ctx.filesDir, "src/$id.jpg")
        BitmapIO.saveJpeg(bmp, file, 95)
        val auto = DocProcessor.detectInBitmap(bmp)
        val page = ScanPage(
            sourcePath = file.absolutePath,
            srcWidth = bmp.width,
            srcHeight = bmp.height,
            autoQuad = auto,
            quad = auto ?: Quad.inset(bmp.width, bmp.height),
            id = id,
        )
        bmp.recycle()
        DocumentSession.addDraft(page)
        return page
    }

    /** Saves the final rendered page, its thumbnail and OCR text. */
    suspend fun saveResult(ctx: Context, page: ScanPage, result: Bitmap, blurScore: Double) {
        page.version++
        val out = File(ctx.filesDir, "pages/${page.id}_${page.version}.jpg")
        BitmapIO.saveJpeg(result, out, 90)
        val thumb = File(ctx.filesDir, "thumbs/${page.id}_${page.version}.jpg")
        BitmapIO.saveJpeg(BitmapIO.thumbnail(result), thumb, 85)
        page.processedPath?.let { File(it).delete() }
        page.thumbPath?.let { File(it).delete() }
        page.processedPath = out.absolutePath
        page.thumbPath = thumb.absolutePath
        page.width = result.width
        page.height = result.height
        page.blurScore = blurScore
        page.ocrLines = try { OcrEngine.recognize(result) } catch (e: Exception) { null }
    }

    /** Full auto pipeline used for batch import. */
    suspend fun autoProcess(ctx: Context, page: ScanPage) {
        val src = BitmapIO.decodeFile(ctx, page.sourcePath, SOURCE_MAX_SIDE)
        val prep = DocProcessor.prepare(src, page.quad, page.deblur)
        src.recycle()
        val bmp = DocProcessor.applyFilter(prep.rgb, page.filter, page.rotation)
        prep.release()
        saveResult(ctx, page, bmp, prep.blurScore)
        bmp.recycle()
    }
}
