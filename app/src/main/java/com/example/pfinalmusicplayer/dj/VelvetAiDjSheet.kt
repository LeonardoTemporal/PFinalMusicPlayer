package com.example.pfinalmusicplayer.dj

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.DialogDjRemoteBinding
import com.example.pfinalmusicplayer.databinding.SheetVelvetAiDjBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

// Estudio agéntico conversacional Velvet AI con memoria de sesión, Shimmer y modo nube prioritario
class VelvetAiDjSheet(
    private val context: Context,
    private val coordinador: CoordinadorAiDj,
    private val snapshotProvider: (mensaje: String) -> ConsultaDj,
    private val voiceSpeaker: VelvetVoiceSpeaker?,
    private val accentColor: Int,
    private val configStore: PrefsConfigDjRemoto? = null,
    private val healthChecker: ((String) -> Boolean)? = null,
    private val onMicRequested: () -> Unit
) {
    private val binding = SheetVelvetAiDjBinding.inflate(LayoutInflater.from(context))
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var dismissed = false
    // Turno en curso; se cancela al cerrar el panel para que sus acciones nunca se apliquen (AIDJ-14)
    private var turnoActual: TurnoDj? = null
    // Si la última respuesta vino del motor local, el indicador muestra el respaldo (AIDJ-24)
    private var ultimaRespuestaFueLocal = false

    private val chatAdapter = DjChatAdapter(
        accentColor = accentColor,
        onSuggestionClick = { sug -> enviarMensaje(sug) },
        onRetryClick = { orden -> enviarMensaje(orden) }
    )

    private val dialog = BottomSheetDialog(context, R.style.ThemeOverlay_PFinalMusicPlayer_BottomSheetDialog).apply {
        setContentView(binding.root)
        @Suppress("DEPRECATION")
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (context.resources.configuration.screenWidthDp >= 600) {
            behavior.maxWidth = (640 * context.resources.displayMetrics.density).toInt()
        }
        behavior.skipCollapsed = true
        // Desactiva arrastre en la hoja para que RecyclerView, selección y teclado nunca entren en conflicto
        behavior.isDraggable = false
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        setOnDismissListener {
            dismissed = true
            turnoActual?.cancelar()
            binding.shimmerThinking.stopShimmer()
            voiceSpeaker?.stop()
            executor.shutdownNow()
        }
    }

    init {
        binding.btnSend.setCardBackgroundColor(accentColor)
        binding.ivDjEmblem.setColorFilter(accentColor)
        binding.ivCabinaEq.setColorFilter(accentColor)
        binding.cardDjEmblem.strokeColor = ColorUtils.setAlphaComponent(accentColor, 0x88)

        configurarListaMensajes()
        configurarInsetsYAltura()
        construirChipsRapidos()
        configurarEntradas()
        actualizarIndicadorModo()
        actualizarBotonVoz()
        actualizarContextoCabina()

        if (SesionChatDj.mensajes.isEmpty()) {
            SesionChatDj.agregarMensaje(
                MensajeChatUi(
                    id = SesionChatDj.nuevoId(),
                    esUsuario = false,
                    texto = construirSaludoInicial(),
                    sugerencias = listOf(
                        context.getString(R.string.dj_chip_recommend),
                        context.getString(R.string.dj_chip_eq_headphones),
                        context.getString(R.string.dj_chip_lyrics)
                    )
                )
            )
        }
        refrescarListaMensajes(scrollAlFinal = true)
    }

    private fun construirSaludoInicial(): String {
        val snap = snapshotProvider("")
        val actual = snap.canciones.getOrNull(snap.indiceActual)
        return if (actual != null && actual.titulo.isNotBlank()) {
            context.getString(R.string.dj_welcome_with_song_fmt, actual.titulo, actual.artista)
        } else {
            context.getString(R.string.dj_welcome)
        }
    }

    fun show() = dialog.show()

    fun dismiss() {
        dismissed = true
        turnoActual?.cancelar()
        binding.shimmerThinking.stopShimmer()
        voiceSpeaker?.stop()
        executor.shutdownNow()
        dialog.dismiss()
    }

    fun recibirDictado(texto: String) {
        if (texto.isBlank()) return
        enviarMensaje(texto)
    }

    fun mostrarAviso(texto: String) {
        agregarMensaje(
            MensajeChatUi(
                id = SesionChatDj.nuevoId(),
                esUsuario = false,
                texto = texto
            )
        )
    }

    fun mostrarRespuestaExterna(texto: String, etiqueta: String? = null) {
        if (dismissed || texto.isBlank()) return
        mainHandler.post {
            if (dismissed) return@post
            agregarMensaje(
                MensajeChatUi(
                    id = SesionChatDj.nuevoId(),
                    esUsuario = false,
                    texto = texto,
                    etiquetasAcciones = listOfNotNull(etiqueta)
                )
            )
            actualizarContextoCabina()
            if (SesionChatDj.vozActiva) {
                voiceSpeaker?.speak(texto)
            }
        }
    }

    fun actualizarContextoCabina() {
        if (dismissed) return
        val snap = snapshotProvider("")
        val actual = snap.canciones.getOrNull(snap.indiceActual)
        binding.tvLiveTrackNow.text = if (actual != null) {
            val estado = context.getString(
                if (snap.reproduciendo) R.string.dj_cabina_playing else R.string.dj_cabina_paused
            )
            val origen = if (actual.esRemota) context.getString(R.string.dj_cabina_track_cloud) else ""
            context.getString(R.string.dj_cabina_track_fmt, estado, actual.titulo, actual.artista, origen)
        } else {
            context.getString(R.string.dj_cabina_idle)
        }
        val pistasLabel = if (snap.canciones.size == 1) {
            context.getString(R.string.dj_cabina_count_one)
        } else {
            context.getString(R.string.dj_cabina_count_many, snap.canciones.size)
        }
        binding.tvLiveAudioProfile.text = context.getString(
            R.string.dj_cabina_profile_fmt,
            snap.perfilAcustico.label,
            snap.gravesPorciento,
            snap.velocidad.toString(),
            pistasLabel
        )
    }

    private fun configurarListaMensajes() {
        binding.rvMessages.apply {
            layoutManager = LinearLayoutManager(context).apply { stackFromEnd = true }
            adapter = chatAdapter
            itemAnimator = null
        }
    }

    private fun configurarInsetsYAltura() {
        val density = context.resources.displayMetrics.density
        val baseBottom = binding.root.paddingBottom
        val baseLeft = binding.root.paddingLeft
        val baseTop = binding.root.paddingTop
        val baseRight = binding.root.paddingRight
        val maxSheetH = (context.resources.displayMetrics.heightPixels * 0.86f).toInt()
            .coerceAtLeast((440 * density).toInt())

        binding.root.layoutParams = binding.root.layoutParams?.apply {
            height = maxSheetH
        } ?: android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            maxSheetH
        )

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val bottomPad = maxOf(ime.bottom, nav.bottom)
            view.setPadding(baseLeft, baseTop, baseRight, baseBottom + bottomPad)
            if (ime.bottom > 0) desplazarAlFinal()
            insets
        }
    }

    private fun construirChipsRapidos() {
        val sugerencias = listOf(
            R.string.dj_chip_recommend,
            R.string.dj_chip_eq_headphones,
            R.string.dj_chip_rock_lofi,
            R.string.dj_chip_lyrics,
            R.string.dj_chip_fft,
            R.string.dj_chip_bass_up
        )
        val stroke = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x77))
        val fill = ColorStateList.valueOf(context.getColor(R.color.studio_surface_elevated))
        sugerencias.forEach { resId ->
            val label = context.getString(resId)
            val chip = Chip(context).apply {
                text = label
                textSize = 12f
                chipBackgroundColor = fill
                chipStrokeColor = stroke
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(context.getColor(R.color.studio_text_primary))
                setOnClickListener { enviarMensaje(label) }
            }
            binding.chipQuickCommands.addView(chip)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun configurarEntradas() {
        binding.etPrompt.showSoftInputOnFocus = true
        binding.etPrompt.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                view.parent?.requestDisallowInterceptTouchEvent(true)
            }
            false
        }
        binding.etPrompt.setOnClickListener {
            binding.etPrompt.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(binding.etPrompt, InputMethodManager.SHOW_IMPLICIT)
        }
        binding.etPrompt.doAfterTextChanged { editable ->
            binding.btnClearPrompt.visibility = if (editable.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        binding.btnClearPrompt.setOnClickListener {
            binding.etPrompt.editableText?.clear()
            binding.etPrompt.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.showSoftInput(binding.etPrompt, InputMethodManager.SHOW_IMPLICIT)
        }
        binding.btnCloseDj.setOnClickListener { dismiss() }
        binding.btnResetChat.setOnClickListener {
            SesionChatDj.limpiar()
            SesionChatDj.agregarMensaje(
                MensajeChatUi(
                    id = SesionChatDj.nuevoId(),
                    esUsuario = false,
                    texto = construirSaludoInicial(),
                    sugerencias = listOf(
                        context.getString(R.string.dj_chip_recommend),
                        context.getString(R.string.dj_chip_eq_headphones)
                    )
                )
            )
            refrescarListaMensajes(scrollAlFinal = true)
        }

        binding.btnSend.setOnClickListener {
            val texto = binding.etPrompt.text?.toString().orEmpty()
            binding.etPrompt.editableText?.clear()
            enviarMensaje(texto)
        }
        binding.etPrompt.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                binding.btnSend.performClick()
                true
            } else {
                false
            }
        }
        binding.btnMic.setOnClickListener { onMicRequested() }
        binding.btnDjMode.setOnLongClickListener {
            if (configStore != null) abrirDialogoServidorRemoto(configStore)
            true
        }
        binding.btnVoiceToggle.setOnClickListener {
            if (!SesionChatDj.vozActiva && voiceSpeaker?.isAvailable() != true) {
                mostrarAviso(context.getString(R.string.dj_tts_unavailable))
                return@setOnClickListener
            }
            SesionChatDj.vozActiva = !SesionChatDj.vozActiva
            if (!SesionChatDj.vozActiva) voiceSpeaker?.stop()
            actualizarBotonVoz()
            val aviso = context.getString(
                if (SesionChatDj.vozActiva) R.string.dj_voice_on_notice else R.string.dj_voice_off_notice
            )
            mostrarAviso(aviso)
        }
    }

    private fun enviarMensaje(mensajeCrudo: String) {
        val texto = mensajeCrudo.trim()
        if (texto.isNotEmpty()) {
            agregarMensaje(
                MensajeChatUi(
                    id = SesionChatDj.nuevoId(),
                    esUsuario = true,
                    texto = texto
                )
            )
        }
        val consultaBase = snapshotProvider(texto)
        val consulta = consultaBase.copy(historial = SesionChatDj.historialTurnos.toList())
        if (texto.isNotEmpty()) {
            SesionChatDj.registrarTurno(rolUsuario = true, texto = texto)
        }

        if (dismissed) return
        val turno = TurnoDj(coordinador, consulta).also { turnoActual = it }
        mostrarEstadoPensando(true)
        executor.execute {
            // Fase 1 en segundo plano: nunca lanza excepciones, así el indicador de espera siempre se retira (AIDJ-15)
            val resultado = turno.interpretar()
            mainHandler.post {
                if (dismissed || turno.cancelado) return@post
                mostrarEstadoPensando(false)
                // Fase 2 en el hilo principal, el mismo que procesa el cierre del panel (AIDJ-14)
                val aplicacion = turno.aplicarSiVigente(resultado)
                val respuesta = when (resultado) {
                    is ResultadoDj.Exito -> {
                        ultimaRespuestaFueLocal = IndicadorModoDj.esRespuestaLocal(resultado.textoRespuesta)
                        // Las insignias muestran solo lo que de verdad se aplicó (AIDJ-17)
                        val aplicadas = turno.informe?.aplicadas.orEmpty()
                        val badges = aplicadas.mapNotNull { etiquetaAccion(it) }.distinct()
                        agregarMensaje(
                            MensajeChatUi(
                                id = SesionChatDj.nuevoId(),
                                esUsuario = false,
                                texto = resultado.textoRespuesta,
                                etiquetasAcciones = badges,
                                sugerencias = resultado.sugerencias
                            )
                        )
                        resultado.textoRespuesta
                    }
                    is ResultadoDj.Fallo -> {
                        agregarMensaje(
                            MensajeChatUi(
                                id = SesionChatDj.nuevoId(),
                                esUsuario = false,
                                texto = resultado.mensajeUsuario,
                                esError = true,
                                ordenOriginalReintento = texto
                            )
                        )
                        resultado.mensajeUsuario
                    }
                }
                // El historial guarda el resultado real del turno para el siguiente (AIDJ-18)
                turno.turnoParaHistorial()?.let { nota ->
                    SesionChatDj.registrarTurno(rolUsuario = false, texto = nota.texto)
                }
                if (aplicacion == AplicacionTurno.CON_FALLAS) {
                    // Qué hizo y qué no pudo hacer, con opción de reintentar (AIDJ-17)
                    turno.avisoParaOyente()?.let { aviso ->
                        agregarMensaje(
                            MensajeChatUi(
                                id = SesionChatDj.nuevoId(),
                                esUsuario = false,
                                texto = aviso,
                                esError = true,
                                ordenOriginalReintento = texto
                            )
                        )
                    }
                }
                actualizarIndicadorModo()
                actualizarContextoCabina()
                if (SesionChatDj.vozActiva) {
                    voiceSpeaker?.speak(respuesta)
                }
            }
        }
    }

    private fun mostrarEstadoPensando(pensando: Boolean) {
        binding.btnSend.isEnabled = !pensando
        binding.btnMic.isEnabled = !pensando
        binding.btnSend.alpha = if (pensando) 0.55f else 1.0f
        if (pensando) {
            binding.shimmerThinking.visibility = View.VISIBLE
            binding.shimmerThinking.startShimmer()
        } else {
            binding.shimmerThinking.stopShimmer()
            binding.shimmerThinking.visibility = View.GONE
        }
    }

    private fun abrirDialogoServidorRemoto(store: PrefsConfigDjRemoto) {
        val dlgBinding = DialogDjRemoteBinding.inflate(LayoutInflater.from(context))
        val actual = store.load()
        dlgBinding.etRemoteUrl.setText(actual.baseUrl)
        dlgBinding.etRemoteToken.setText(actual.appToken)
        dlgBinding.switchRemoteEnabled.isChecked = actual.activo
        dlgBinding.switchAllowLocalFallback.isChecked = actual.respaldoLocalPermitido
        dlgBinding.btnResetProvisioned.visibility =
            if (store.hayProvisionIntegrada()) View.VISIBLE else View.GONE

        dlgBinding.btnTestHealth.setOnClickListener {
            val url = dlgBinding.etRemoteUrl.text?.toString().orEmpty().trim()
            dlgBinding.tvHealthResult.visibility = View.VISIBLE
            dlgBinding.tvHealthResult.setText(R.string.dj_remote_testing)
            executor.execute {
                val ok = healthChecker?.invoke(url) == true
                mainHandler.post {
                    if (dismissed) return@post
                    dlgBinding.tvHealthResult.setText(if (ok) R.string.dj_remote_ok else R.string.dj_remote_fail)
                }
            }
        }

        val dialogRemoto = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dj_remote_title)
            .setView(dlgBinding.root)
            .setPositiveButton(R.string.dj_remote_save) { _, _ ->
                store.save(
                    ConfigDjRemoto(
                        baseUrl = dlgBinding.etRemoteUrl.text?.toString().orEmpty(),
                        appToken = dlgBinding.etRemoteToken.text?.toString().orEmpty(),
                        activo = dlgBinding.switchRemoteEnabled.isChecked,
                        respaldoLocalPermitido = dlgBinding.switchAllowLocalFallback.isChecked
                    ),
                    comoEdicionManual = true
                )
                ultimaRespuestaFueLocal = false
                actualizarIndicadorModo()
            }
            .setNegativeButton(R.string.dj_remote_cancel, null)
            .create()

        dlgBinding.btnResetProvisioned.setOnClickListener {
            store.restablecerAProvisionada()
            ultimaRespuestaFueLocal = false
            val rest = store.load()
            dlgBinding.etRemoteUrl.setText(rest.baseUrl)
            dlgBinding.etRemoteToken.setText(rest.appToken)
            dlgBinding.switchRemoteEnabled.isChecked = rest.activo
            dlgBinding.switchAllowLocalFallback.isChecked = rest.respaldoLocalPermitido
            actualizarIndicadorModo()
            dlgBinding.tvHealthResult.visibility = View.VISIBLE
            dlgBinding.tvHealthResult.setText(R.string.dj_mode_cloud_only)
        }

        dialogRemoto.show()
    }

    // Indicador del modo: nube (verde), respaldo local (ámbar) o sin asistente (AIDJ-24)
    private fun actualizarIndicadorModo() {
        val cfg = configStore?.load()
        val modo = IndicadorModoDj.resolver(cfg, ultimaRespuestaFueLocal)
        val resId = when (modo) {
            ModoAsistenteDj.NUBE ->
                if (cfg?.respaldoLocalPermitido == false) R.string.dj_mode_cloud_only else R.string.dj_mode_cloud_hybrid
            ModoAsistenteDj.RESPALDO_LOCAL -> R.string.dj_mode_local
            ModoAsistenteDj.SIN_ASISTENTE -> R.string.dj_mode_cloud_unconfigured
        }
        binding.tvDjMode.setText(resId)
        val dotColor = when (modo) {
            ModoAsistenteDj.NUBE -> 0xFF22C55E.toInt()
            ModoAsistenteDj.RESPALDO_LOCAL -> 0xFFF59E0B.toInt()
            ModoAsistenteDj.SIN_ASISTENTE -> context.getColor(R.color.studio_text_secondary)
        }
        binding.viewStatusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(dotColor)
        }
        binding.tvDjMode.setTextColor(
            if (modo == ModoAsistenteDj.NUBE) accentColor else context.getColor(R.color.studio_text_secondary)
        )
    }

    private fun agregarMensaje(mensaje: MensajeChatUi) {
        SesionChatDj.agregarMensaje(mensaje)
        refrescarListaMensajes(scrollAlFinal = true)
    }

    private fun refrescarListaMensajes(scrollAlFinal: Boolean) {
        val copia = SesionChatDj.mensajes.toList()
        chatAdapter.submitList(copia) {
            if (scrollAlFinal && copia.isNotEmpty()) {
                desplazarAlFinal()
            }
        }
    }

    private fun desplazarAlFinal() {
        val count = chatAdapter.itemCount
        if (count > 0) {
            binding.rvMessages.post {
                binding.rvMessages.smoothScrollToPosition(count - 1)
            }
        }
    }

    private fun actualizarBotonVoz() {
        val color = if (SesionChatDj.vozActiva) accentColor else context.getColor(R.color.studio_text_secondary)
        binding.btnVoiceToggle.setColorFilter(color)
    }

    private fun etiquetaAccion(accion: AccionDj): String? = when (accion) {
        is AccionDj.ReproducirPista -> "Pista seleccionada"
        is AccionDj.Pausar -> "Reproducción pausada"
        is AccionDj.Reanudar -> "Reproducción reanudada"
        is AccionDj.Siguiente -> "Siguiente pista"
        is AccionDj.Anterior -> "Pista anterior"
        is AccionDj.AlternarAleatorio -> if (accion.activo) "Aleatorio activado" else "Aleatorio desactivado"
        is AccionDj.AlternarRepetir -> if (accion.activo) "Repetir activado" else "Repetir desactivado"
        is AccionDj.CambiarVelocidad -> "Velocidad ${accion.velocidad}x"
        is AccionDj.AplicarPerfilAcustico -> "Sonido ${accion.perfil.label}"
        is AccionDj.AjustarGraves -> "Graves ${accion.porciento}%"
        is AccionDj.AjustarBandasEq -> "Ecualizador ajustado"
        is AccionDj.SaltarPosicion -> if (accion.deltaMs != null) {
            val sec = accion.deltaMs / 1000L
            if (sec >= 0) "Salto +${sec}s" else "Salto ${sec}s"
        } else {
            "Ir a ${(accion.posicionMs ?: 0L) / 1000L}s"
        }
        is AccionDj.MostrarLetraSincronizada -> "Letras abiertas"
        is AccionDj.GestionarCaratulaHd -> if (accion.restaurarOriginal) "Portada original" else "Carátula HD"
        is AccionDj.AlternarEspectro -> if (accion.fftVivo) "Onda en vivo" else "Onda suave"
        is AccionDj.AlternarFavoritoActual -> if (accion.activo) "Guardada en Favoritos" else "Quitada de Favoritos"
        is AccionDj.BuscarEnCatalogoEnLinea -> "Buscando: ${accion.termino}"
        is AccionDj.AccionDesconocida,
        is AccionDj.SoloResponder -> null
    }
}
