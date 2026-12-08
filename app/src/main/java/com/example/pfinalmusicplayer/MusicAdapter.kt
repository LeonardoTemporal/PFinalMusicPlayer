package com.example.pfinalmusicplayer

import androidx.core.content.ContextCompat
import android.os.Handler
import android.os.Looper
import androidx.recyclerview.widget.AdapterListUpdateCallback
import com.example.pfinalmusicplayer.library.DiferenciasEnSegundoPlano
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import android.content.Intent
import android.graphics.Typeface
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.example.pfinalmusicplayer.collection.ColeccionDialogs
import com.example.pfinalmusicplayer.collection.ProveedorColeccionMusical
import com.example.pfinalmusicplayer.databinding.MusicItemBinding

// Adaptador DiffUtil con acciones rápidas para marcar Favorito y añadir a Playlists en pistas locales o de la nube
class MusicAdapter(
    private val listaCanciones: ArrayList<AudioModel>,
    private val onCollectionChanged: () -> Unit = {}
) : RecyclerView.Adapter<MusicAdapter.ViewHolder>() {

    private var ultimaRutaActiva: String = ""
    private var ultimoIdActivo: Long = -1L

    class ViewHolder(val binding: MusicItemBinding) : RecyclerView.ViewHolder(binding.root)

    // Diferencias calculadas fuera del hilo de la interfaz; solo se aplica el cambio más reciente (LIB-3)
    private val diferencias = DiferenciasEnSegundoPlano<AudioModel>(
        ejecutor = EJECUTOR_DIFERENCIAS,
        publicar = { tarea -> MANEJADOR_PRINCIPAL.post(tarea) },
        mismoElemento = { a, b -> if (a.id != 0L && b.id != 0L) a.id == b.id else a.ruta == b.ruta },
        inicial = listaCanciones
    )

    fun actualizarLista(nuevas: List<AudioModel>) {
        val rutaActiva = MyMediaPlayer.currentSong()?.ruta.orEmpty()
        val idActivo = MyMediaPlayer.currentSongId
        // Si cambió la pista activa, todas las filas se redibujan para mover el resaltado
        val cambioActivo = rutaActiva != ultimaRutaActiva || idActivo != ultimoIdActivo
        diferencias.enviar(nuevas, AdapterListUpdateCallback(this), contenidoCambiado = cambioActivo) { aplicada ->
            ultimaRutaActiva = rutaActiva
            ultimoIdActivo = idActivo
            listaCanciones.clear()
            listaCanciones.addAll(aplicada)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = MusicItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val dataSong = listaCanciones[position]
        val context = holder.itemView.context
        val coleccion = ProveedorColeccionMusical.obtener(context)

        holder.binding.titulo.text = dataSong.titulo
        val durMs = dataSong.duracion.toLongOrNull() ?: 0L
        val origenTexto = when {
            !dataSong.esRemota -> dataSong.genero
            dataSong.licencia.isNotBlank() && durMs >= 45_000L ->
                listOf(dataSong.genero, dataSong.licencia).filter { it.isNotBlank() }.joinToString(" · ")
            dataSong.licencia.isNotBlank() ->
                listOf(dataSong.genero, dataSong.licencia).filter { it.isNotBlank() }.joinToString(" · ")
            durMs >= 45_000L ->
                listOf(dataSong.genero, "Nube").filter { it.isNotBlank() }.joinToString(" · ")
            else ->
                listOf(dataSong.genero.ifBlank { "En línea" }, "Muestra").joinToString(" · ")
        }
        holder.binding.artista.text = if (origenTexto.isNotBlank()) {
            "${dataSong.artista} · $origenTexto"
        } else {
            dataSong.artista
        }
        holder.binding.duracionItem.text = MyMediaPlayer.formatDuration(durMs)

        val esFav = coleccion.esFavorita(dataSong)
        holder.binding.btnItemFavorite.setImageResource(
            if (esFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
        )

        holder.binding.btnItemFavorite.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val ahoraFav = coleccion.alternarFavorito(dataSong)
            holder.binding.btnItemFavorite.setImageResource(
                if (ahoraFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
            )
            view.scaleX = 0.8f
            view.scaleY = 0.8f
            view.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
            Toast.makeText(
                context,
                if (ahoraFav) R.string.fav_added_toast else R.string.fav_removed_toast,
                Toast.LENGTH_SHORT
            ).show()
            onCollectionChanged()
        }

        holder.binding.btnItemPlaylist.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            ColeccionDialogs.mostrarSelectorPlaylist(context, dataSong) {
                onCollectionChanged()
            }
        }

        val current = MyMediaPlayer.currentSong()
        val isCurrentSong = (dataSong.id != 0L && dataSong.id == MyMediaPlayer.currentSongId) ||
            (current != null && current.ruta.isNotBlank() && current.ruta == dataSong.ruta)
        if (isCurrentSong) {
            holder.binding.rowContainer.setBackgroundResource(R.drawable.bg_active_song_row)
            holder.binding.titulo.setTextColor(MyMediaPlayer.currentAccentColor)
            holder.binding.titulo.setTypeface(null, Typeface.BOLD)
        } else {
            val outValue = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
            holder.binding.rowContainer.setBackgroundResource(outValue.resourceId)
            holder.binding.titulo.setTextColor(ContextCompat.getColor(holder.binding.root.context, R.color.velvet_text))
            holder.binding.titulo.setTypeface(null, Typeface.NORMAL)
        }

        AlbumArtHelper.loadCover(
            context = context,
            song = dataSong,
            sizePx = 160,
            imageView = holder.binding.imagen
        )

        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener

            MyMediaPlayer.resetPlayer()
            MyMediaPlayer.currentIndex = pos
            val snapshot = ArrayList(listaCanciones)
            MyMediaPlayer.songList = snapshot

            val intent = Intent(context, MusicPlayerActivity::class.java).apply {
                putExtra("Lista", snapshot)
                putExtra("RESUMIR", false)
            }
            context.startActivity(intent)
        }
    }

    override fun getItemCount(): Int = listaCanciones.size

    private companion object {
        val EJECUTOR_DIFERENCIAS: ExecutorService = Executors.newSingleThreadExecutor { tarea ->
            Thread(tarea, "velvet-diferencias").apply { isDaemon = true }
        }
        val MANEJADOR_PRINCIPAL = Handler(Looper.getMainLooper())
    }
}
