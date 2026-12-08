package com.example.pfinalmusicplayer.catalog

import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.ItemGenreCardBinding

// Adaptador visual tipo Bento de tarjetas de géneros para explorar el catálogo en la nube
class GenreCardAdapter(
    private val categorias: List<CategoriaCatalogo>,
    private var seleccionada: CategoriaCatalogo,
    private val onSelect: (CategoriaCatalogo) -> Unit
) : RecyclerView.Adapter<GenreCardAdapter.Holder>() {

    class Holder(val binding: ItemGenreCardBinding) : RecyclerView.ViewHolder(binding.root)

    fun actualizarSeleccion(nueva: CategoriaCatalogo) {
        val prevIdx = categorias.indexOf(seleccionada)
        val newIdx = categorias.indexOf(nueva)
        seleccionada = nueva
        if (prevIdx >= 0) notifyItemChanged(prevIdx)
        if (newIdx >= 0 && newIdx != prevIdx) notifyItemChanged(newIdx)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemGenreCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(b)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val cat = categorias[position]
        val activa = cat == seleccionada
        val density = holder.itemView.resources.displayMetrics.density
        val esquema = esquemaVisual(cat)

        holder.binding.tvGenreTitle.text = cat.etiqueta
        holder.binding.tvGenreSubtitle.text = cat.subtitulo
        holder.binding.ivGenreIcon.setImageResource(esquema.iconRes)
        holder.binding.ivGenreIcon.setColorFilter(esquema.accent)

        holder.binding.genreGradientBox.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                ColorUtils.setAlphaComponent(esquema.topColor, if (activa) 0xEE else 0xBB),
                0xFF131728.toInt()
            )
        )
        holder.binding.cardGenreRoot.strokeWidth = ((if (activa) 2f else 1f) * density).toInt().coerceAtLeast(1)
        holder.binding.cardGenreRoot.strokeColor = if (activa) {
            esquema.accent
        } else {
            ColorUtils.setAlphaComponent(esquema.accent, 0x44)
        }

        holder.itemView.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            actualizarSeleccion(cat)
            onSelect(cat)
        }
    }

    override fun getItemCount(): Int = categorias.size

    private data class EsquemaGenero(val topColor: Int, val accent: Int, val iconRes: Int)

    private fun esquemaVisual(cat: CategoriaCatalogo): EsquemaGenero = when (cat) {
        CategoriaCatalogo.DESTACADOS -> EsquemaGenero(0xFF134E4A.toInt(), 0xFF22C55E.toInt(), R.drawable.ic_ai_sparkle)
        CategoriaCatalogo.ELECTRONICA -> EsquemaGenero(0xFF312E81.toInt(), 0xFF38BDF8.toInt(), R.drawable.ic_equalizer)
        CategoriaCatalogo.ROCK -> EsquemaGenero(0xFF7F1D1D.toInt(), 0xFFFB7185.toInt(), R.drawable.ic_equalizer)
        CategoriaCatalogo.JAZZ_LOFI -> EsquemaGenero(0xFF78350F.toInt(), 0xFFFBBF24.toInt(), R.drawable.ic_cloud_explore)
        CategoriaCatalogo.POP -> EsquemaGenero(0xFF581C87.toInt(), 0xFFC084FC.toInt(), R.drawable.ic_cloud_explore)
        CategoriaCatalogo.LATINO -> EsquemaGenero(0xFF7C2D12.toInt(), 0xFFFB923C.toInt(), R.drawable.ic_cloud_explore)
        CategoriaCatalogo.CLASICA -> EsquemaGenero(0xFF1E3A8A.toInt(), 0xFF93C5FD.toInt(), R.drawable.ic_library_music)
        CategoriaCatalogo.VOCAL_LETRAS -> EsquemaGenero(0xFF164E63.toInt(), 0xFF2DD4BF.toInt(), R.drawable.ic_lyrics)
    }
}
