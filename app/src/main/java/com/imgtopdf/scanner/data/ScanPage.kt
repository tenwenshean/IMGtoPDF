package com.imgtopdf.scanner.data

import java.util.UUID

enum class FilterMode(val label: String) {
    MAGIC("Magic clean"),
    ORIGINAL("Original"),
    GRAY("Grayscale"),
    BW("B&W text"),
}

/** One OCR line; box is in processed-page pixel coordinates. */
data class OcrLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

class ScanPage(
    val sourcePath: String,
    val srcWidth: Int,
    val srcHeight: Int,
    /** Auto-detected corners (TL,TR,BR,BL as x,y pairs) in source pixels, or null if none found. */
    val autoQuad: FloatArray?,
    var quad: FloatArray,
    val id: String = UUID.randomUUID().toString(),
) {
    var filter: FilterMode = FilterMode.MAGIC
    var deblur: Boolean = true
    var rotation: Int = 0
    var processedPath: String? = null
    var thumbPath: String? = null
    var width = 0
    var height = 0
    var blurScore = 0.0
    var ocrLines: List<OcrLine>? = null
    var version = 0
}

/** In-memory document being built. */
object DocumentSession {
    val pages = mutableListOf<ScanPage>()
    private val drafts = mutableMapOf<String, ScanPage>()

    fun addDraft(p: ScanPage) { drafts[p.id] = p }
    fun find(id: String?): ScanPage? = id?.let { i -> pages.firstOrNull { it.id == i } ?: drafts[i] }
    fun isDraft(id: String) = drafts.containsKey(id)
    fun discardDraft(id: String) { drafts.remove(id) }
    fun commit(p: ScanPage) {
        drafts.remove(p.id)
        if (pages.none { it.id == p.id }) pages.add(p)
    }
}
