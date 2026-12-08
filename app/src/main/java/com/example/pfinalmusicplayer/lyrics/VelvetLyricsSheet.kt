package com.example.pfinalmusicplayer.lyrics

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.SheetVelvetLyricsBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.concurrent.Executors

// Panel de letras sincronizadas tipo karaoke con normalización automática y buscador manual LRC
class VelvetLyricsSheet(
    private val context: Context,
    private val consulta: ConsultaMetadatosPista,
    private val accentColor: Int,
    private val positionProvider: () -> Long,
    private val onSeekTo: (Long) -> Unit
) {
    private val binding = SheetVelvetLyricsBinding.inflate(LayoutInflater.from(context))
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val adaptadorRemoto = AdaptadorLetrasLrcLib()
    private val repositorio = RepositorioLetras(adaptadorRemoto, PrefsCacheLetrasStore(context))

    private var lineasSincronizadas: List<LineaLetra> = emptyList()
    private val lineViews = mutableListOf<TextView>()
    private var indiceActivoActual = -2
    private var dismissed = false

    private val syncRunnable = object : Runnable {
        override fun run() {
            if (dismissed || lineasSincronizadas.isEmpty()) return
            val activo = LrcParser.indiceActivo(lineasSincronizadas, positionProvider())
            if (activo != indiceActivoActual) {
                aplicarResaltado(activo)
            }
            mainHandler.postDelayed(this, 250L)
        }
    }

    private val dialog = BottomSheetDialog(context, R.style.ThemeOverlay_PFinalMusicPlayer_BottomSheetDialog).apply {
        setContentView(binding.root)
        @Suppress("DEPRECATION")
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (context.resources.configuration.screenWidthDp >= 600) {
            behavior.maxWidth = (620 * context.resources.displayMetrics.density).toInt()
        }
        behavior.skipCollapsed = true
        behavior.isDraggable = false
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        setOnDismissListener {
            dismissed = true
            mainHandler.removeCallbacks(syncRunnable)
            executor.shutdownNow()
        }
    }

    init {
        binding.tvLyricsTrackTitle.text = consulta.titulo
        binding.tvLyricsArtist.text = consulta.artista
        binding.btnManualLyricsSearch.setTextColor(accentColor)

        val limpio = NormalizadorConsultaLetras.limpiar(consulta.titulo, consulta.artista)
        val sugerenciaInicial = listOf(limpio.artista, limpio.titulo)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        binding.etManualLyricsQuery.setText(sugerenciaInicial)

        binding.etManualLyricsQuery.showSoftInputOnFocus = true
        val abrirTecladoManual = {
            binding.etManualLyricsQuery.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(binding.etManualLyricsQuery, InputMethodManager.SHOW_IMPLICIT)
        }
        binding.layoutManualLyricsSearch.setOnClickListener { abrirTecladoManual() }
        binding.etManualLyricsQuery.setOnClickListener { abrirTecladoManual() }

        binding.btnManualLyricsSearch.setOnClickListener {
            ejecutarBusquedaManual()
        }
        binding.etManualLyricsQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                ejecutarBusquedaManual()
                true
            } else {
                false
            }
        }
    }

    fun show() {
        dialog.show()
        cargarLetras()
    }

    fun dismiss() {
        dismissed = true
        mainHandler.removeCallbacks(syncRunnable)
        executor.shutdownNow()
        dialog.dismiss()
    }

    private fun cargarLetras() {
        binding.progressLyrics.visibility = View.VISIBLE
        binding.tvLyricsEmpty.visibility = View.GONE
        binding.scrollLyrics.visibility = View.GONE
        executor.execute {
            val resultado = repositorio.obtener(consulta)
            mainHandler.post {
                if (dismissed) return@post
                binding.progressLyrics.visibility = View.GONE
                mostrarResultado(resultado)
            }
        }
    }

    private fun ejecutarBusquedaManual() {
        val termino = binding.etManualLyricsQuery.text?.toString().orEmpty().trim()
        if (termino.isEmpty()) return
        binding.progressLyrics.visibility = View.VISIBLE
        binding.tvLyricsEmpty.visibility = View.GONE
        binding.scrollLyrics.visibility = View.GONE
        binding.tvLyricsBadge.setText(R.string.lyrics_loading)

        executor.execute {
            val resultado = adaptadorRemoto.buscarPorTerminoLibre(termino)
            if (resultado is ResultadoLetras.Sincronizadas || resultado is ResultadoLetras.TextoPlano) {
                repositorio.guardarAsociacionManual(consulta.claveCache, resultado)
            }
            mainHandler.post {
                if (dismissed) return@post
                binding.progressLyrics.visibility = View.GONE
                mostrarResultado(resultado)
                if (resultado is ResultadoLetras.Sincronizadas || resultado is ResultadoLetras.TextoPlano) {
                    Toast.makeText(context, R.string.lyrics_manual_saved, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun mostrarResultado(resultado: ResultadoLetras) {
        mainHandler.removeCallbacks(syncRunnable)
        when (resultado) {
            is ResultadoLetras.Sincronizadas -> {
                lineasSincronizadas = resultado.lineas
                binding.tvLyricsBadge.text = context.getString(
                    if (resultado.desdeCache) R.string.lyrics_badge_cache else R.string.lyrics_badge_synced
                )
                construirLineasSincronizadas(resultado.lineas)
                mainHandler.post(syncRunnable)
            }
            is ResultadoLetras.TextoPlano -> {
                lineasSincronizadas = emptyList()
                binding.tvLyricsBadge.text = context.getString(
                    if (resultado.desdeCache) R.string.lyrics_badge_cache else R.string.lyrics_badge_plain
                )
                mostrarTextoPlano(resultado.texto)
            }
            is ResultadoLetras.Instrumental -> {
                lineasSincronizadas = emptyList()
                binding.tvLyricsBadge.setText(R.string.lyrics_badge_plain)
                mostrarMensajeVacio(R.string.lyrics_instrumental)
            }
            is ResultadoLetras.NoEncontradas -> {
                lineasSincronizadas = emptyList()
                binding.tvLyricsBadge.setText(R.string.lyrics_open)
                mostrarMensajeVacio(R.string.lyrics_not_found)
            }
            is ResultadoLetras.ErrorRed -> {
                lineasSincronizadas = emptyList()
                binding.tvLyricsBadge.setText(R.string.lyrics_open)
                mostrarMensajeVacio(R.string.lyrics_error)
            }
        }
    }

    private fun construirLineasSincronizadas(lineas: List<LineaLetra>) {
        binding.scrollLyrics.visibility = View.VISIBLE
        binding.tvLyricsEmpty.visibility = View.GONE
        binding.lyricsContainer.removeAllViews()
        lineViews.clear()
        val padV = (10f * context.resources.displayMetrics.density).toInt()
        val padH = (6f * context.resources.displayMetrics.density).toInt()

        for (linea in lineas) {
            val tv = TextView(context).apply {
                text = linea.texto
                textSize = 17f
                setPadding(padH, padV, padH, padV)
                setTextColor(context.getColor(R.color.studio_text_secondary))
                setOnClickListener { view ->
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onSeekTo(linea.tiempoMs)
                    val nuevoIdx = LrcParser.indiceActivo(lineasSincronizadas, linea.tiempoMs)
                    aplicarResaltado(nuevoIdx)
                }
            }
            lineViews += tv
            binding.lyricsContainer.addView(tv)
        }
        aplicarResaltado(LrcParser.indiceActivo(lineas, positionProvider()))
    }

    private fun aplicarResaltado(activo: Int) {
        indiceActivoActual = activo
        val primary = context.getColor(R.color.studio_text_primary)
        val secondary = context.getColor(R.color.studio_text_secondary)

        lineViews.forEachIndexed { idx, tv ->
            val esActivo = idx == activo
            val yaPaso = activo >= 0 && idx < activo
            tv.setTextColor(if (esActivo) accentColor else if (yaPaso) secondary else primary)
            tv.alpha = when {
                esActivo -> 1f
                yaPaso -> 0.55f
                else -> 0.85f
            }
            tv.typeface = if (esActivo) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.scaleX = if (esActivo) 1.03f else 1.0f
            tv.scaleY = if (esActivo) 1.03f else 1.0f
        }

        if (activo in lineViews.indices) {
            val vista = lineViews[activo]
            binding.scrollLyrics.post {
                val targetY = (vista.top - binding.scrollLyrics.height / 3).coerceAtLeast(0)
                binding.scrollLyrics.smoothScrollTo(0, targetY)
            }
        }
    }

    private fun mostrarTextoPlano(texto: String) {
        binding.scrollLyrics.visibility = View.VISIBLE
        binding.tvLyricsEmpty.visibility = View.GONE
        binding.lyricsContainer.removeAllViews()
        lineViews.clear()
        val tv = TextView(context).apply {
            text = texto
            textSize = 15f
            setLineSpacing(6f, 1.15f)
            setTextColor(context.getColor(R.color.studio_text_primary))
        }
        binding.lyricsContainer.addView(tv)
    }

    private fun mostrarMensajeVacio(resId: Int) {
        binding.scrollLyrics.visibility = View.GONE
        binding.tvLyricsEmpty.visibility = View.VISIBLE
        binding.tvLyricsEmpty.setText(resId)
    }
}
