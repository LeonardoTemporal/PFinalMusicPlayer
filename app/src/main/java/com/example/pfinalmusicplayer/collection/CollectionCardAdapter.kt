package com.example.pfinalmusicplayer.collection

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.example.pfinalmusicplayer.AudioModel
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.ItemCollectionCardBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

sealed interface TarjetaColeccionUi {
    data class Favoritos(val cantidad: Int) : TarjetaColeccionUi
    data object CrearNueva : TarjetaColeccionUi
    data class Playlist(val lista: ListaReproduccionUsuario) : TarjetaColeccionUi
}

// Tarjetas horizontales para alternar entre Mis Favoritos, crear nueva playlist o abrir una playlist guardada
class CollectionCardAdapter(
    private val onClick: (TarjetaColeccionUi) -> Unit,
    private val onLongPressPlaylist: (ListaReproduccionUsuario) -> Unit
) : RecyclerView.Adapter<CollectionCardAdapter.Holder>() {

    private val items = mutableListOf<TarjetaColeccionUi>()
    private var idActiva: String = ID_FAVORITOS

    class Holder(val binding: ItemCollectionCardBinding) : RecyclerView.ViewHolder(binding.root)

    fun actualizar(
        nuevas: List<TarjetaColeccionUi>,
        seleccionActivaId: String
    ) {
        items.clear()
        items.addAll(nuevas)
        idActiva = seleccionActivaId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemCollectionCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(b)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val density = ctx.resources.displayMetrics.density
        val b = holder.binding

        val (titulo, subtitulo, iconRes, tint, seleccionId) = when (item) {
            is TarjetaColeccionUi.Favoritos -> {
                val cnt = when (item.cantidad) {
                    0 -> ctx.getString(R.string.fav_card_count_zero)
                    1 -> ctx.getString(R.string.fav_card_count_one)
                    else -> ctx.getString(R.string.fav_card_count_many, item.cantidad)
                }
                DatosVisuales(
                    ctx.getString(R.string.fav_card_title),
                    cnt,
                    R.drawable.ic_heart_filled,
                    0xFFFB7185.toInt(),
                    ID_FAVORITOS
                )
            }
            is TarjetaColeccionUi.CrearNueva -> DatosVisuales(
                ctx.getString(R.string.playlist_new_title),
                ctx.getString(R.string.playlist_new_subtitle),
                R.drawable.ic_playlist_add,
                0xFF22C55E.toInt(),
                "__new__"
            )
            is TarjetaColeccionUi.Playlist -> {
                val n = item.lista.pistas.size
                val cnt = if (n == 1) {
                    ctx.getString(R.string.playlist_count_one)
                } else {
                    ctx.getString(R.string.playlist_count_many, n)
                }
                DatosVisuales(
                    item.lista.nombre,
                    cnt,
                    R.drawable.ic_library_music,
                    0xFF38BDF8.toInt(),
                    item.lista.id
                )
            }
        }

        val activa = seleccionId == idActiva && item !is TarjetaColeccionUi.CrearNueva
        b.tvCollectionTitle.text = titulo
        b.tvCollectionCount.text = subtitulo
        b.ivCollectionIcon.setImageResource(iconRes)
        b.ivCollectionIcon.setColorFilter(tint)

        b.cardCollectionRoot.strokeWidth = ((if (activa) 2f else 1f) * density).toInt().coerceAtLeast(1)
        b.cardCollectionRoot.strokeColor = if (activa) {
            tint
        } else {
            ColorUtils.setAlphaComponent(tint, 0x44)
        }
        b.cardCollectionRoot.setCardBackgroundColor(
            if (activa) 0xFF212842.toInt() else ctx.getColor(R.color.studio_surface_elevated)
        )

        holder.itemView.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick(item)
        }
        holder.itemView.setOnLongClickListener {
            if (item is TarjetaColeccionUi.Playlist) {
                onLongPressPlaylist(item.lista)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    private data class DatosVisuales(
        val titulo: String,
        val subtitulo: String,
        val iconRes: Int,
        val tint: Int,
        val seleccionId: String
    )

    companion object {
        const val ID_FAVORITOS = "__favs__"
    }
}

// Diálogos limpios para crear playlists, añadir una pista o guardar toda una selección de género
object ColeccionDialogs {

    fun mostrarSelectorPlaylist(
        context: Context,
        cancion: AudioModel,
        onChanged: () -> Unit = {}
    ) {
        val gestor = ProveedorColeccionMusical.obtener(context)
        val listas = gestor.obtenerListas()
        if (listas.isEmpty()) {
            mostrarCrearPlaylist(context, listOf(cancion), onChanged)
            return
        }

        val etiquetas = mutableListOf<String>()
        etiquetas += context.getString(R.string.playlist_dialog_create_option)
        listas.forEach { pl ->
            val marca = if (pl.pistas.any { GestorColeccionMusical.mismaCancion(it, cancion) }) " ✓" else ""
            etiquetas += "${pl.nombre} (${pl.pistas.size})$marca"
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.playlist_dialog_pick_title)
            .setItems(etiquetas.toTypedArray()) { _, which ->
                if (which == 0) {
                    mostrarCrearPlaylist(context, listOf(cancion), onChanged)
                } else {
                    val destino = listas[which - 1]
                    val agregada = gestor.agregarALista(destino.id, cancion)
                    val msg = if (agregada) {
                        context.getString(R.string.playlist_added_fmt, destino.nombre)
                    } else {
                        context.getString(R.string.playlist_already_in_fmt, destino.nombre)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }
            .setNegativeButton(R.string.dj_remote_cancel, null)
            .show()
    }

    fun mostrarCrearPlaylist(
        context: Context,
        pistasIniciales: List<AudioModel> = emptyList(),
        onCreated: () -> Unit = {}
    ) {
        val density = context.resources.displayMetrics.density
        val contenedor = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (22 * density).toInt()
            val padT = (12 * density).toInt()
            setPadding(padH, padT, padH, 0)
        }
        val input = EditText(context).apply {
            setHint(R.string.playlist_dialog_name_hint)
            isSingleLine = true
            minHeight = (48 * density).toInt()
        }
        contenedor.addView(input)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.playlist_dialog_new_title)
            .setView(contenedor)
            .setPositiveButton(R.string.playlist_dialog_create_btn) { _, _ ->
                val nombre = input.text?.toString().orEmpty().trim()
                val creada = ProveedorColeccionMusical.obtener(context).crearLista(nombre, pistasIniciales)
                if (creada != null) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.playlist_created_fmt, creada.nombre),
                        Toast.LENGTH_SHORT
                    ).show()
                    onCreated()
                }
            }
            .setNegativeButton(R.string.dj_remote_cancel, null)
            .show()
    }

    fun confirmarEliminarPlaylist(
        context: Context,
        lista: ListaReproduccionUsuario,
        onDeleted: () -> Unit
    ) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.playlist_delete_title)
            .setMessage(context.getString(R.string.playlist_delete_msg_fmt, lista.nombre))
            .setPositiveButton(R.string.playlist_delete_btn) { _, _ ->
                if (ProveedorColeccionMusical.obtener(context).eliminarLista(lista.id)) {
                    Toast.makeText(context, R.string.playlist_deleted_toast, Toast.LENGTH_SHORT).show()
                    onDeleted()
                }
            }
            .setNegativeButton(R.string.dj_remote_cancel, null)
            .show()
    }
}
