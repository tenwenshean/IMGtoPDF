package com.imgtopdf.scanner.ui

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.imgtopdf.scanner.data.ScanPage
import com.imgtopdf.scanner.databinding.ItemPageBinding

class PagesAdapter(
    private val onClick: (ScanPage) -> Unit,
    private val onLongClick: (ScanPage) -> Unit,
) : RecyclerView.Adapter<PagesAdapter.VH>() {

    private var items: List<ScanPage> = emptyList()

    fun submit(list: List<ScanPage>) { items = list; notifyDataSetChanged() }

    class VH(val b: ItemPageBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val p = items[position]
        h.b.thumb.setImageBitmap(p.thumbPath?.let { BitmapFactory.decodeFile(it) })
        val words = p.ocrLines?.sumOf { l -> l.text.split(Regex("\\s+")).count { it.isNotBlank() } }
        h.b.label.text = "Page ${position + 1}" + (words?.let { " · $it words" } ?: "")
        h.b.root.setOnClickListener { onClick(p) }
        h.b.root.setOnLongClickListener { onLongClick(p); true }
    }
}
