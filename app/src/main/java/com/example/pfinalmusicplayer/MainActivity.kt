package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.library.Antirrebote
import com.example.pfinalmusicplayer.library.CargadorUltimoResultado
import com.example.pfinalmusicplayer.library.PoliticaTecladoBusqueda
import com.example.pfinalmusicplayer.library.ProgramadorHandler
import com.example.pfinalmusicplayer.library.RepositorioBibliotecaLocal
import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.pfinalmusicplayer.catalog.AdaptadorCatalogoPublico
import com.example.pfinalmusicplayer.catalog.CategoriaCatalogo
import com.example.pfinalmusicplayer.catalog.CombinadorBiblioteca
import com.example.pfinalmusicplayer.catalog.FiltroFuenteBiblioteca
import com.example.pfinalmusicplayer.catalog.GenreCardAdapter
import com.example.pfinalmusicplayer.catalog.PrefsCacheCatalogoStore
import com.example.pfinalmusicplayer.catalog.RepositorioCatalogoEnLinea
import com.example.pfinalmusicplayer.catalog.ResultadoCatalogo
import com.example.pfinalmusicplayer.collection.ColeccionDialogs
import com.example.pfinalmusicplayer.collection.CollectionCardAdapter
import com.example.pfinalmusicplayer.collection.ProveedorColeccionMusical
import com.example.pfinalmusicplayer.collection.TarjetaColeccionUi
import com.example.pfinalmusicplayer.databinding.ActivityMainBinding
import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import com.google.android.material.chip.Chip
import java.util.concurrent.Executors
import kotlin.random.Random

// Pantalla principal estructurada en 3 secciones: Biblioteca, Explorador Nube por géneros y Favoritos/Playlists
class MainActivity : AppCompatActivity() {

    private enum class SeccionVista {
        BIBLIOTECA,
        NUBE,
        COLECCIONES
    }

    private val binding by lazy { ActivityMainBinding.inflate(layoutInflater) }

    private val todasLasCanciones = ArrayList<AudioModel>()
    private val cancionesEnLinea = ArrayList<AudioModel>()
    private val cancionesMostradas = ArrayList<AudioModel>()
    private lateinit var adapter: MusicAdapter
    private lateinit var genreAdapter: GenreCardAdapter
    private lateinit var collectionAdapter: CollectionCardAdapter

    private val repoCatalogo by lazy {
        RepositorioCatalogoEnLinea(
            AdaptadorCatalogoPublico { PrefsConfigDjRemoto(this).load() },
            PrefsCacheCatalogoStore(this)
        )
    }
    private val coleccion by lazy { ProveedorColeccionMusical.obtener(this) }

    private val catalogExecutor = Executors.newSingleThreadExecutor()
    // Biblioteca fluida: consulta en segundo plano y búsqueda con pausa de escritura (LIB-1, LIB-2)
    private val bibliotecaExecutor = Executors.newSingleThreadExecutor()
    private val cargadorBiblioteca by lazy {
        CargadorUltimoResultado<List<AudioModel>>(bibliotecaExecutor) { tarea ->
            miniHandler.post { if (!isDestroyed) tarea.run() }
        }
    }
    private val antirreboteBusqueda by lazy {
        Antirrebote<String>(Antirrebote.ESPERA_BUSQUEDA_MS, ProgramadorHandler(miniHandler)) { texto ->
            filtrarCanciones(texto)
        }
    }
    private var seccionActiva = SeccionVista.BIBLIOTECA
    private var filtroBiblioteca = FiltroFuenteBiblioteca.TODO
    private var categoriaActiva = CategoriaCatalogo.DESTACADOS
    private var coleccionSeleccionadaId = CollectionCardAdapter.ID_FAVORITOS
    private var consultaCatalogoToken = 0
    private var avisoOfflineMostrado = false
    private var searchOnlineRunnable: Runnable? = null

    private val miniHandler = Handler(Looper.getMainLooper())

    // Intentos de mostrar el teclado del buscador en la secuencia en curso (LIB-4)
    private var intentosTeclado = 0
    private val reintentoTeclado = Runnable { aplicarPasoTeclado() }

    // El aviso de teclado físico se muestra una sola vez por pantalla para no repetirlo en cada toque (LIB-5)
    private var avisoTecladoFisicoMostrado = false
    private var miniDiscAnimator: ObjectAnimator? = null
    private val miniProgressRunnable = object : Runnable {
        override fun run() {
            actualizarProgresoMiniPlayer()
            miniHandler.postDelayed(this, 400L)
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            cargarCanciones()
        } else {
            cambiarSeccion(SeccionVista.NUBE)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        configurarListaYControles()
        configurarNavegacionSecciones()
        construirChipsBiblioteca()
        configurarExploradorNubeYColecciones()
        configurarMiniPlayer()
        verificarPermisoInicial()
        cargarCategoriaCatalogo(CategoriaCatalogo.DESTACADOS, forzarRed = false)
    }

    override fun onResume() {
        super.onResume()
        if (tienePermisoAudio()) {
            cargarCanciones()
        }
        refrescarTarjetasColecciones()
        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
        actualizarMiniPlayer()
        miniHandler.removeCallbacks(miniProgressRunnable)
        miniHandler.post(miniProgressRunnable)
    }

    override fun onPause() {
        super.onPause()
        cancelarPedidoTeclado()
        miniHandler.removeCallbacks(miniProgressRunnable)
        miniDiscAnimator?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        miniDiscAnimator?.cancel()
        searchOnlineRunnable?.let { miniHandler.removeCallbacks(it) }
        miniHandler.removeCallbacks(miniProgressRunnable)
        catalogExecutor.shutdownNow()
        antirreboteBusqueda.cancelar()
        bibliotecaExecutor.shutdownNow()
    }

    private fun configurarListaYControles() {
        adapter = MusicAdapter(cancionesMostradas) {
            refrescarTarjetasColecciones()
            if (seccionActiva == SeccionVista.COLECCIONES) {
                filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
            }
        }
        val esTabletAncha = resources.configuration.screenWidthDp >= 600
        binding.recicla.layoutManager = if (esTabletAncha) {
            GridLayoutManager(this, 2)
        } else {
            LinearLayoutManager(this)
        }
        binding.recicla.adapter = adapter

        binding.swipeRefresh.setColorSchemeColors(ContextCompat.getColor(this, R.color.velvet_accent))
        binding.swipeRefresh.setProgressBackgroundColorSchemeColor(ContextCompat.getColor(this, R.color.velvet_surface_raised))
        binding.swipeRefresh.setOnRefreshListener {
            if (tienePermisoAudio()) cargarCanciones()
            when (seccionActiva) {
                SeccionVista.COLECCIONES -> {
                    binding.swipeRefresh.isRefreshing = false
                    refrescarTarjetasColecciones()
                    filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                }
                else -> {
                    val textoBusqueda = binding.etBuscar.text?.toString().orEmpty().trim()
                    if (textoBusqueda.length >= 2) {
                        buscarEnCatalogoEnLinea(textoBusqueda, forzarRed = true)
                    } else {
                        cargarCategoriaCatalogo(categoriaActiva, forzarRed = true)
                    }
                }
            }
        }

        binding.etBuscar.showSoftInputOnFocus = true
        binding.searchBarContainer.setOnClickListener {
            abrirTecladoBusqueda()
        }
        binding.etBuscar.setOnClickListener {
            abrirTecladoBusqueda()
        }
        // El primer toque solo enfoca el campo (no llega al click): el foco también arranca los intentos (LIB-4)
        binding.etBuscar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) iniciarPedidoTeclado() else cancelarPedidoTeclado()
        }
        binding.etBuscar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                val limpio = binding.etBuscar.text?.toString().orEmpty().trim()
                if (limpio.length >= 2 && (seccionActiva == SeccionVista.NUBE ||
                        (seccionActiva == SeccionVista.BIBLIOTECA && filtroBiblioteca == FiltroFuenteBiblioteca.TODO))
                ) {
                    searchOnlineRunnable?.let { miniHandler.removeCallbacks(it) }
                    buscarEnCatalogoEnLinea(limpio, forzarRed = true)
                }
                ocultarTecladoSuave(binding.etBuscar)
                true
            } else {
                false
            }
        }

        binding.etBuscar.doAfterTextChanged { text ->
            val query = text?.toString().orEmpty()
            binding.btnClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
            antirreboteBusqueda.enviar(query)

            searchOnlineRunnable?.let { miniHandler.removeCallbacks(it) }
            val limpio = query.trim()
            val permiteRed = seccionActiva == SeccionVista.NUBE ||
                (seccionActiva == SeccionVista.BIBLIOTECA && filtroBiblioteca == FiltroFuenteBiblioteca.TODO)
            if (limpio.length >= 2 && permiteRed) {
                val task = Runnable { buscarEnCatalogoEnLinea(limpio, forzarRed = false) }
                searchOnlineRunnable = task
                miniHandler.postDelayed(task, 300L)
            }
        }

        binding.btnClearSearch.setOnClickListener {
            binding.etBuscar.editableText?.clear()
            abrirTecladoBusqueda()
        }

        binding.btnShuffleAll.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val base = if (cancionesMostradas.isNotEmpty()) {
                cancionesMostradas
            } else {
                CombinadorBiblioteca.fusionarSinDuplicados(todasLasCanciones, cancionesEnLinea)
            }
            if (base.isEmpty()) {
                Toast.makeText(this, R.string.player_empty_title, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            MyMediaPlayer.resetPlayer()
            MyMediaPlayer.isShuffle = true
            val snapshot = ArrayList(base)
            MyMediaPlayer.songList = snapshot
            MyMediaPlayer.currentIndex = Random.nextInt(snapshot.size)

            val intent = Intent(this, MusicPlayerActivity::class.java).apply {
                putExtra("Lista", snapshot)
                putExtra("RESUMIR", false)
            }
            startActivity(intent)
        }

        binding.btnHomeAiDj.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (MyMediaPlayer.songList.isNotEmpty() && (MyMediaPlayer.isPrepared || MyMediaPlayer.isPreparing)) {
                val intent = Intent(this, MusicPlayerActivity::class.java).apply {
                    putExtra("Lista", ArrayList(MyMediaPlayer.songList))
                    putExtra("RESUMIR", true)
                    putExtra("OPEN_AI_DJ", true)
                }
                startActivity(intent)
                return@setOnClickListener
            }

            val base = if (cancionesMostradas.isNotEmpty()) {
                cancionesMostradas
            } else {
                CombinadorBiblioteca.fusionarSinDuplicados(todasLasCanciones, cancionesEnLinea)
            }
            if (base.isEmpty()) {
                Toast.makeText(this, R.string.player_empty_title, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            MyMediaPlayer.resetPlayer()
            val snapshot = ArrayList(base)
            MyMediaPlayer.songList = snapshot
            MyMediaPlayer.currentIndex = 0
            val intent = Intent(this, MusicPlayerActivity::class.java).apply {
                putExtra("Lista", snapshot)
                putExtra("RESUMIR", false)
                putExtra("OPEN_AI_DJ", true)
            }
            startActivity(intent)
        }
    }

    // Enfoca el buscador por un toque del oyente y arranca los intentos de mostrar el teclado (LIB-4)
    private fun abrirTecladoBusqueda() {
        binding.etBuscar.isFocusable = true
        binding.etBuscar.isFocusableInTouchMode = true
        binding.etBuscar.requestFocus()
        iniciarPedidoTeclado()
    }

    // Empieza de cero la secuencia; el primer intento espera al siguiente ciclo para que el campo ya esté
    // conectado al teclado del sistema
    private fun iniciarPedidoTeclado() {
        cancelarPedidoTeclado()
        intentosTeclado = 0
        binding.etBuscar.post(reintentoTeclado)
    }

    // Detiene los intentos pendientes al salir de la pantalla, del buscador o al ocultar el teclado
    private fun cancelarPedidoTeclado() {
        binding.etBuscar.removeCallbacks(reintentoTeclado)
    }

    // Aplica el paso que decide PoliticaTecladoBusqueda: pedir el teclado, avisar o terminar (LIB-4, LIB-5)
    private fun aplicarPasoTeclado() {
        if (isFinishing || isDestroyed) return
        val campo = binding.etBuscar
        val tecladoVisible = ViewCompat.getRootWindowInsets(campo)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        when (PoliticaTecladoBusqueda.siguiente(intentosTeclado, tecladoVisible, campo.hasFocus(), tecladoFisicoActivo())) {
            PoliticaTecladoBusqueda.Paso.PedirTeclado -> {
                intentosTeclado++
                mostrarTecladoSuave(campo)
                campo.postDelayed(reintentoTeclado, PoliticaTecladoBusqueda.ESPERA_COMPROBACION_MS)
            }
            PoliticaTecladoBusqueda.Paso.AvisarTecladoFisico -> if (!avisoTecladoFisicoMostrado) {
                avisoTecladoFisicoMostrado = true
                Toast.makeText(this, R.string.lib_hardware_keyboard_hint, Toast.LENGTH_LONG).show()
            }
            PoliticaTecladoBusqueda.Paso.Terminar -> Unit
        }
    }

    // Hay un teclado físico conectado y abierto: el sistema puede preferirlo al teclado en pantalla (LIB-5)
    private fun tecladoFisicoActivo(): Boolean {
        val config = resources.configuration
        return config.keyboard != Configuration.KEYBOARD_NOKEYS &&
            config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    // Pide el teclado como acción directa del oyente; una petición implícita puede ignorarse en tabletas (LIB-4)
    private fun mostrarTecladoSuave(target: View) {
        WindowCompat.getInsetsController(window, target).show(WindowInsetsCompat.Type.ime())
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(target, 0)
    }

    private fun ocultarTecladoSuave(target: View) {
        cancelarPedidoTeclado()
        WindowCompat.getInsetsController(window, target).hide(WindowInsetsCompat.Type.ime())
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(target.windowToken, 0)
    }

    private fun configurarNavegacionSecciones() {
        binding.btnTabLibrary.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            cambiarSeccion(SeccionVista.BIBLIOTECA)
        }
        binding.btnTabCloud.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            cambiarSeccion(SeccionVista.NUBE)
        }
        binding.btnTabCollections.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            cambiarSeccion(SeccionVista.COLECCIONES)
        }
    }

    private fun cambiarSeccion(nueva: SeccionVista) {
        seccionActiva = nueva
        val primary = ContextCompat.getColor(this, R.color.studio_text_primary)
        val secondary = ContextCompat.getColor(this, R.color.studio_text_secondary)

        listOf(
            binding.btnTabLibrary to (nueva == SeccionVista.BIBLIOTECA),
            binding.btnTabCloud to (nueva == SeccionVista.NUBE),
            binding.btnTabCollections to (nueva == SeccionVista.COLECCIONES)
        ).forEach { (tab, activa) ->
            if (activa) {
                tab.setBackgroundResource(R.drawable.bg_segmented_tab_active)
                tab.setTextColor(primary)
            } else {
                tab.background = null
                tab.setTextColor(secondary)
            }
        }

        binding.canciones.setText(
            when (nueva) {
                SeccionVista.BIBLIOTECA -> R.string.section_library_title
                SeccionVista.NUBE -> R.string.section_cloud_title
                SeccionVista.COLECCIONES -> R.string.section_collections_title
            }
        )

        binding.scrollCatalogChips.visibility = if (nueva == SeccionVista.BIBLIOTECA) View.VISIBLE else View.GONE
        binding.cloudExplorerSection.visibility = if (nueva == SeccionVista.NUBE) View.VISIBLE else View.GONE
        binding.collectionsSection.visibility = if (nueva == SeccionVista.COLECCIONES) View.VISIBLE else View.GONE

        if (nueva == SeccionVista.NUBE && cancionesEnLinea.isEmpty()) {
            cargarCategoriaCatalogo(categoriaActiva, forzarRed = false)
        }
        if (nueva == SeccionVista.COLECCIONES) {
            refrescarTarjetasColecciones()
        }
        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
    }

    private fun construirChipsBiblioteca() {
        val accent = ContextCompat.getColor(this, R.color.studio_accent)
        val surfaceElev = ContextCompat.getColor(this, R.color.studio_surface_elevated)
        val chipBg = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(ColorUtils.setAlphaComponent(accent, 0x44), surfaceElev)
        )
        val strokeColor = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, ColorUtils.setAlphaComponent(Color.WHITE, 0x22))
        )

        fun crearChip(etiqueta: String, seleccionado: Boolean = false, onClick: () -> Unit): Chip {
            return Chip(this).apply {
                id = View.generateViewId()
                text = etiqueta
                isCheckable = true
                isChecked = seleccionado
                chipBackgroundColor = chipBg
                chipStrokeColor = strokeColor
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(ContextCompat.getColor(context, R.color.studio_text_primary))
                setOnClickListener { onClick() }
            }
        }

        binding.chipGroupCatalog.addView(
            crearChip(getString(R.string.catalog_filter_all), seleccionado = true) {
                filtroBiblioteca = FiltroFuenteBiblioteca.TODO
                filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
            }
        )
        binding.chipGroupCatalog.addView(
            crearChip(getString(R.string.catalog_filter_local)) {
                filtroBiblioteca = FiltroFuenteBiblioteca.LOCAL
                filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
            }
        )
    }

    private fun configurarExploradorNubeYColecciones() {
        genreAdapter = GenreCardAdapter(
            categorias = CategoriaCatalogo.entries,
            seleccionada = categoriaActiva
        ) { cat ->
            categoriaActiva = cat
            binding.tvCloudSectionLabel.text = "${cat.etiqueta} · ${cat.subtitulo}"
            cargarCategoriaCatalogo(cat, forzarRed = false)
        }
        val esTablet = resources.configuration.screenWidthDp >= 600
        binding.rvGenreCards.layoutManager = if (esTablet) {
            GridLayoutManager(this, 2, RecyclerView.HORIZONTAL, false)
        } else {
            LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        }
        binding.rvGenreCards.adapter = genreAdapter

        binding.btnSaveCloudToPlaylist.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (cancionesMostradas.isEmpty()) return@setOnClickListener
            ColeccionDialogs.mostrarCrearPlaylist(this, cancionesMostradas.toList()) {
                refrescarTarjetasColecciones()
            }
        }

        collectionAdapter = CollectionCardAdapter(
            onClick = { tarjeta ->
                when (tarjeta) {
                    is TarjetaColeccionUi.Favoritos -> {
                        coleccionSeleccionadaId = CollectionCardAdapter.ID_FAVORITOS
                        refrescarTarjetasColecciones()
                        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                    }
                    is TarjetaColeccionUi.CrearNueva -> {
                        ColeccionDialogs.mostrarCrearPlaylist(this) {
                            val recien = coleccion.obtenerListas().firstOrNull()
                            if (recien != null) coleccionSeleccionadaId = recien.id
                            refrescarTarjetasColecciones()
                            filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                        }
                    }
                    is TarjetaColeccionUi.Playlist -> {
                        coleccionSeleccionadaId = tarjeta.lista.id
                        refrescarTarjetasColecciones()
                        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                    }
                }
            },
            onLongPressPlaylist = { lista ->
                ColeccionDialogs.confirmarEliminarPlaylist(this, lista) {
                    if (coleccionSeleccionadaId == lista.id) {
                        coleccionSeleccionadaId = CollectionCardAdapter.ID_FAVORITOS
                    }
                    refrescarTarjetasColecciones()
                    filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                }
            }
        )
        binding.rvCollectionCards.layoutManager =
            LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        binding.rvCollectionCards.adapter = collectionAdapter
        refrescarTarjetasColecciones()
    }

    private fun refrescarTarjetasColecciones() {
        if (!::collectionAdapter.isInitialized) return
        val favs = coleccion.obtenerFavoritos()
        val listas = coleccion.obtenerListas()
        if (coleccionSeleccionadaId != CollectionCardAdapter.ID_FAVORITOS &&
            listas.none { it.id == coleccionSeleccionadaId }
        ) {
            coleccionSeleccionadaId = CollectionCardAdapter.ID_FAVORITOS
        }
        val items = buildList {
            add(TarjetaColeccionUi.Favoritos(favs.size))
            add(TarjetaColeccionUi.CrearNueva)
            listas.forEach { add(TarjetaColeccionUi.Playlist(it)) }
        }
        collectionAdapter.actualizar(items, coleccionSeleccionadaId)
    }

    private fun cargarCategoriaCatalogo(
        categoria: CategoriaCatalogo,
        forzarRed: Boolean
    ) {
        consultarCatalogoAsync(
            termino = categoria.consultaSemilla,
            forzarRed = forzarRed,
            reemplazarListaRemota = true
        )
    }

    private fun buscarEnCatalogoEnLinea(termino: String, forzarRed: Boolean) {
        consultarCatalogoAsync(
            termino = termino,
            forzarRed = forzarRed,
            reemplazarListaRemota = false
        )
    }

    private fun consultarCatalogoAsync(
        termino: String,
        forzarRed: Boolean,
        reemplazarListaRemota: Boolean
    ) {
        val token = ++consultaCatalogoToken
        binding.progressCatalog.visibility = View.VISIBLE
        val textoActivo = binding.etBuscar.text?.toString().orEmpty()
        if (textoActivo.isNotBlank() && cancionesMostradas.isEmpty()) {
            mostrarEstadoVacio("Buscando en la nube…", "Consultando fuentes musicales para \"$textoActivo\"…")
        }

        catalogExecutor.execute {
            val res = repoCatalogo.buscarPistas(termino, limite = 32, forzarRed = forzarRed)
            val nuevas = if (res is ResultadoCatalogo.Exito) repoCatalogo.comoAudioModels(res.pistas) else emptyList()

            miniHandler.post {
                if (isDestroyed || isFinishing || token != consultaCatalogoToken) return@post
                binding.progressCatalog.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false

                when (res) {
                    is ResultadoCatalogo.Exito -> {
                        if (reemplazarListaRemota) {
                            cancionesEnLinea.clear()
                            cancionesEnLinea.addAll(nuevas)
                        } else {
                            val combinadas = CombinadorBiblioteca.fusionarSinDuplicados(nuevas, cancionesEnLinea)
                            cancionesEnLinea.clear()
                            cancionesEnLinea.addAll(combinadas)
                        }
                        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                    }
                    is ResultadoCatalogo.ErrorRed -> {
                        if (!avisoOfflineMostrado && todasLasCanciones.isEmpty() && cancionesEnLinea.isEmpty()) {
                            avisoOfflineMostrado = true
                            Toast.makeText(this, R.string.catalog_offline_hint, Toast.LENGTH_SHORT).show()
                        }
                        filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
                    }
                }
            }
        }
    }

    private fun configurarMiniPlayer() {
        val reduceMotion = try {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
        if (!reduceMotion) {
            miniDiscAnimator = ObjectAnimator.ofFloat(binding.miniCover, View.ROTATION, 0f, 360f).apply {
                duration = 16000L
                interpolator = LinearInterpolator()
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.RESTART
            }
        }

        binding.miniPlayerCard.setOnClickListener {
            if (MyMediaPlayer.songList.isEmpty()) return@setOnClickListener
            val intent = Intent(this, MusicPlayerActivity::class.java).apply {
                putExtra("Lista", ArrayList(MyMediaPlayer.songList))
                putExtra("RESUMIR", true)
            }
            startActivity(intent)
        }

        binding.miniPlayPause.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            MyMediaPlayer.togglePlayPause(this)
            actualizarProgresoMiniPlayer()
        }

        binding.miniNext.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            MyMediaPlayer.skipNext(this)
            actualizarMiniPlayer()
            adapter.actualizarLista(cancionesMostradas.toList())
        }
    }

    private fun actualizarMiniPlayer() {
        val song = MyMediaPlayer.currentSong()
        if ((!MyMediaPlayer.isPrepared && !MyMediaPlayer.isPreparing) || song == null) {
            binding.miniPlayerCard.visibility = View.GONE
            return
        }

        binding.miniPlayerCard.visibility = View.VISIBLE
        binding.miniTitle.text = song.titulo
        binding.miniTitle.isSelected = true
        binding.miniArtist.text = song.artista

        AlbumArtHelper.loadCover(
            context = this,
            song = song,
            sizePx = 128,
            imageView = binding.miniCover
        ) { accent, ambient ->
            MyMediaPlayer.currentAccentColor = accent
            MyMediaPlayer.currentAmbientColor = ambient
            binding.miniProgress.progressTintList = ColorStateList.valueOf(accent)
            binding.miniCoverCard.strokeColor = accent
        }

        actualizarProgresoMiniPlayer()
    }

    private fun actualizarProgresoMiniPlayer() {
        if ((!MyMediaPlayer.isPrepared && !MyMediaPlayer.isPreparing) ||
            binding.miniPlayerCard.visibility != View.VISIBLE
        ) return
        if (MyMediaPlayer.isPreparing) {
            binding.miniProgress.progress = 0
            binding.miniPlayPause.setImageResource(R.drawable.ic_baseline_play_circle_outline_24)
            miniDiscAnimator?.pause()
            return
        }
        val player = MyMediaPlayer.getInstance()
        try {
            val dur = player.duration.coerceAtLeast(1)
            val pos = player.currentPosition.coerceAtLeast(0)
            val isPlaying = player.isPlaying
            binding.miniProgress.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
            binding.miniPlayPause.setImageResource(
                if (isPlaying) {
                    R.drawable.ic_baseline_pause_circle_outline_24
                } else {
                    R.drawable.ic_baseline_play_circle_outline_24
                }
            )
            if (isPlaying) {
                miniDiscAnimator?.let { anim ->
                    if (anim.isPaused) anim.resume() else if (!anim.isStarted) anim.start()
                }
            } else {
                miniDiscAnimator?.pause()
            }
        } catch (_: IllegalStateException) {
        }
    }

    private fun permisoAudioRequerido(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun tienePermisoAudio(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            permisoAudioRequerido()
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun verificarPermisoInicial() {
        if (!tienePermisoAudio()) {
            requestPermissionLauncher.launch(permisoAudioRequerido())
        }
    }

    // Consulta la biblioteca fuera del hilo de la interfaz; solo la recarga más reciente actualiza la lista (LIB-1)
    private fun cargarCanciones() {
        val repositorio = RepositorioBibliotecaLocal(applicationContext)
        cargadorBiblioteca.cargar(
            consulta = { repositorio.consultar() },
            alTerminar = { canciones ->
                todasLasCanciones.clear()
                todasLasCanciones.addAll(canciones)
                binding.swipeRefresh.isRefreshing = false
                filtrarCanciones(binding.etBuscar.text?.toString().orEmpty())
            },
            alFallar = { binding.swipeRefresh.isRefreshing = false }
        )
    }

    private fun filtrarCanciones(query: String) {
        val baseColeccion: List<AudioModel> = when (seccionActiva) {
            SeccionVista.BIBLIOTECA -> CombinadorBiblioteca.combinarYFiltrar(
                locales = todasLasCanciones,
                remotas = cancionesEnLinea,
                filtro = filtroBiblioteca,
                query = ""
            )
            SeccionVista.NUBE -> cancionesEnLinea.toList()
            SeccionVista.COLECCIONES -> {
                if (coleccionSeleccionadaId == CollectionCardAdapter.ID_FAVORITOS) {
                    coleccion.obtenerFavoritos()
                } else {
                    coleccion.obtenerLista(coleccionSeleccionadaId)?.pistas.orEmpty()
                }
            }
        }

        val filtradas = if (query.isBlank()) {
            baseColeccion
        } else {
            CombinadorBiblioteca.combinarYFiltrar(
                locales = baseColeccion,
                remotas = emptyList(),
                filtro = FiltroFuenteBiblioteca.LOCAL,
                query = query
            )
        }

        val totalBase = baseColeccion.size
        val visibles = filtradas.size
        binding.tvContador.text = if (query.isBlank()) {
            if (totalBase == 1) getString(R.string.playlist_count_one) else getString(R.string.playlist_count_many, totalBase)
        } else {
            "$visibles / $totalBase"
        }

        if (filtradas.isEmpty()) {
            val (tituloVacio, subtituloVacio) = when {
                query.isNotBlank() && binding.progressCatalog.visibility == View.VISIBLE ->
                    "Buscando en la nube…" to "Consultando fuentes musicales para \"$query\"…"
                query.isNotBlank() -> getString(R.string.player_empty_title) to "No hay coincidencias para \"$query\""
                seccionActiva == SeccionVista.COLECCIONES && coleccionSeleccionadaId == CollectionCardAdapter.ID_FAVORITOS ->
                    getString(R.string.empty_favorites_title) to getString(R.string.empty_favorites_subtitle)
                seccionActiva == SeccionVista.COLECCIONES ->
                    getString(R.string.player_empty_title) to getString(R.string.empty_playlist_subtitle)
                seccionActiva == SeccionVista.NUBE ->
                    getString(R.string.player_empty_title) to getString(R.string.catalog_offline_hint)
                else ->
                    getString(R.string.player_empty_title) to getString(R.string.player_empty_subtitle)
            }
            mostrarEstadoVacio(tituloVacio, subtituloVacio)
        } else {
            binding.emptyState.visibility = View.GONE
            binding.recicla.visibility = View.VISIBLE
        }
        adapter.actualizarLista(filtradas)
    }

    private fun mostrarEstadoVacio(titulo: String, subtitulo: String) {
        binding.sincanciones.text = titulo
        binding.tvSubtituloVacio.text = subtitulo
        binding.emptyState.visibility = View.VISIBLE
        binding.recicla.visibility = View.GONE
    }
}
