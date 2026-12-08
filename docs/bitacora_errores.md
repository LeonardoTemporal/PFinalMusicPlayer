# Bitácora de Errores y Depuración — Velvet (proyecto PFinalMusicPlayer)

Registro técnico de errores detectados y resueltos durante el desarrollo y pruebas de `PFinalMusicPlayer` (verificado en emulador `Pixel_10_Pro` / `sdk_gphone16k_x86_64`, Android `17`, API Level `37`).

---

### 1. Permisos ignorados en Android 13 o superior (`READ_EXTERNAL_STORAGE`)
- **Síntoma:** Al ejecutar la app siguiendo el mapa mental original en Android 13 (API 33) o superior (incluido el emulador de prueba en Android 17 / API 37), `READ_EXTERNAL_STORAGE` es ignorado para archivos multimedia y la app no obtiene acceso al catálogo de audio, mostrando `"No se encontraron canciones"`.
- **Evidencia:**
  - Mapa mental original (`docs/Music_Player_original.opml` línea 459): `<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" />`.
  - Tras corregirlo, en el emulador `Pixel_10_Pro` (API 37) se capturó el diálogo correcto de Android moderno: `"Allow PFinalMusicPlayer to access music and audio on this device?"` (`docs/evidencias/01_permiso_runtime.png`).
- **Causa:** Desde Android 13 (API 33), Google dividió el permiso general de almacenamiento en permisos granulares; para archivos de audio es obligatorio `READ_MEDIA_AUDIO`.
- **Solución:**
  - En `app/src/main/AndroidManifest.xml` (líneas 5–6): se acotó `READ_EXTERNAL_STORAGE` con `android:maxSdkVersion="32"` y se añadió `<uses-permission android:name="android.permission.READ_MEDIA_AUDIO" />`.
  - En `MainActivity.kt` (`permisoAudioRequerido`, líneas 274–280): se elige `Manifest.permission.READ_MEDIA_AUDIO` si `Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU` y `READ_EXTERNAL_STORAGE` en Android 12 o anterior.
- **Fuente:** Android Developers — *Granular media permissions (Android 13)* (`developer.android.com/about/versions/13/behavior-changes-13#granular-media-permissions`).

---

### 2. Bucle infinito al denegar el permiso en tiempo de ejecución
- **Síntoma:** Si el usuario rechaza el permiso de audio, el flujo del mapa mental vuelve a lanzar el diálogo inmediatamente en ciclo infinito sin dejar ver ni usar la pantalla.
- **Evidencia:** En `docs/Music_Player_original.opml` (líneas 546–550), la rama `false` de `onRequestPermission` ejecutaba `Toast.makeText(...)` seguido de `checarPermiso();`, generando recursión infinita.
- **Causa:** Volver a solicitar el permiso de forma automática dentro del callback de rechazo ignora la decisión del usuario y viola las guías de permisos en Android.
- **Solución:** En `MainActivity.kt` (líneas 49–62): se implementó `ActivityResultContracts.RequestPermission()`. Si `granted == false`, solo se muestra un `Toast` informativo y el estado vacío (`mostrarEstadoVacio`, líneas 395–400).
- **Fuente:** Android Developers — *Request runtime permissions* (`developer.android.com/training/permissions/requesting`).

---

### 3. Errores de sintaxis y nombres de API en el mapa mental (`TITTLE`, `getResolver()`, `isPlayin()`, `+=;`)
- **Síntoma:** Errores de compilación (*Unresolved reference* y errores de sintaxis) al implementar la consulta a `MediaStore` y los controles de `MediaPlayer`.
- **Evidencia:** En `docs/Music_Player_original.opml`: `TITTLE` (línea 565), `getResolver()` (línea 638), `currentIndex +=;` (líneas 1693–1695), `currentIndex -=;` (líneas 1735–1737) e `isPlayin()` (línea 1765).
- **Causa:** Fallos tipográficos y sentencias incompletas en el diagrama guía base que impiden compilar sin corrección manual.
- **Solución:**
  - En `MainActivity.kt` (`cargarCanciones`, líneas 296–358): se usó `MediaStore.Audio.Media.TITLE` y `contentResolver.query(...)`.
  - En `MusicPlayerActivity.kt` (`siguienteCancion`, líneas 309–317; `anteriorCancion`, líneas 319–329; `alternarPlayPausa` y `actualizarEstadoVisualPlayPausa`, líneas 296–366): se corrigió a `mediaPlayer.isPlaying` y actualización circular segura del índice.
- **Fuente:** Android Developers — `MediaStore.Audio.Media` y `MediaPlayer` Reference.

---

### 4. Sobrescritura del tiempo total (`tiempoTotal`) y fallo de UI en `seekbar`
- **Síntoma:** La duración total de la canción (`tiempoTotal`) mostraba la duración fija solo al inicio y luego era reemplazada cada segundo por el tiempo transcurrido, igualando ambos relojes.
- **Evidencia:** En `docs/Music_Player_original.opml` (líneas 1301–1314), el `Runnable` ejecutaba `tiempoTotal.setText(Milisegundos(mediaPlayer.getCurrentPosition()+""))`. Tras corregirlo, en `docs/evidencias/04_reproductor_reproduciendo.png`, `05_controles_y_modos.png` y `07_seekbar_adelantado.png` se observa el progreso avanzando (`00:03` -> `00:06` y `01:24`) mientras `tiempoTotal` permanece fijo (`01:46` / `02:02`).
- **Causa:** Se referenció el `TextView` equivocado (`tiempoTotal` en lugar de `tiempo`) y existía inconsistencia de mayúsculas entre `@+id/tiempoTotal` y `findViewById(R.id.tiempototal)`.
- **Solución:** En `MusicPlayerActivity.kt` (`updateSeekBarRunnable`, líneas 48–61): se actualiza únicamente `binding.tiempo.text = MyMediaPlayer.formatDuration(currentPos.toLong())`, dejando `binding.tiempoTotal` fijo. ViewBinding eliminó el riesgo de IDs mal escritos.
- **Fuente:** Android Developers — *View Binding* y `SeekBar.OnSeekBarChangeListener`.

---

### 5. Acceso por ruta física (`DATA`) y `File.exists()` bajo Scoped Storage (Android 10+)
- **Síntoma:** Al probar o ejecutar en Android 10 (API 29) o superior con políticas de *Scoped Storage*, depender exclusivamente de `File(ruta).exists()` o pasar una ruta de archivo cruda a `MediaPlayer.setDataSource(ruta)` puede fallar al leer archivos compartidos.
- **Evidencia:** El diagrama original proyectaba solo `TITLE`, `DATA` y `DURATION` sin `_ID`. Tras migrar a `ContentUris`, la consulta `MediaStore` en API 37 devolvió `_id=38..42` y `dumpsys audio` confirmó reproducción estable (`piid:87 state:started sampleRate=44100`) en `docs/evidencias/logcat_verificacion.txt` (líneas 3–10).
- **Causa:** Desde Android 10, `MediaStore.Audio.Media.DATA` está restringido/deprecado en favor de URIs `content://` gestionadas por el sistema.
- **Solución:**
  - En `MainActivity.kt` (`cargarCanciones`, líneas 299–349): se proyectó `_ID` y se evita filtrar por `File.exists()` en Android 10 (`API 29`).
  - En `MusicPlayerActivity.kt` (`playMusic`, líneas 265–274) y `MainActivity.kt` (`reproducirSiguienteDesdeMini`, líneas 207–212): se construye `ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)` para llamar `mediaPlayer.setDataSource(applicationContext, uri)` (dejando `ruta` como respaldo).
- **Fuente:** Android Developers — *Access media files from shared storage* (`developer.android.com/training/data-storage/shared/media`).

---

### 6. Fuga de `Handler`/`Cursor`, estados inválidos de `MediaPlayer`, portadas sin carátula y limpieza de Lint
- **Síntoma:** Posible fuga de recursos al cerrar la app sin cerrar `Cursor` o dejando vivo el `Handler` conectado al Singleton `MediaPlayer`; en pruebas en vivo con archivos MP3 sin carátula incrustada, `MediaMetadataRetrieverJNI` registró errores en Logcat; además, la primera corrida de Lint advirtió `Overdraw` en raíz XML, `VectorRaster`, `UseKtx` y 6 drawables sin uso.
- **Evidencia:**
  - En `docs/evidencias/logcat_verificacion.txt` (líneas 49–53, 64, 82, 89): `E MediaMetadataRetrieverJNI: getEmbeddedPicture: Call to getEmbeddedPicture failed.` al procesar MP3 de prueba sin portada embebida; la app no se cerró y generó portadas estilo vinilo armónicas (`03_lista_canciones.png`, `04_reproductor_reproduciendo.png`).
  - En `app/build/reports/lint-results-debug.sarif`: tras configurar `android:windowBackground` en `themes.xml`, usar `.toColorInt()` y limpiar recursos no usados, desaparecieron todos los avisos `Overdraw` y `VectorRaster`.
- **Causa:** Consultar `MediaPlayer.currentPosition`/`isPlaying` durante un `reset()` lanza `IllegalStateException`; los MP3 sin tag de carátula devuelven `null` en `embeddedPicture`; y pintar un color sólido encima de `windowBackground` genera *overdraw*.
- **Solución:**
  - En `MainActivity.kt` (`cargarCanciones`, línea 316): cierre automático del `Cursor` con `.use { cursor -> ... }` y recarga en `onResume()` (líneas 83–91).
  - En `MyMediaPlayer.kt` (líneas 13–57): bandera `isPrepared`, `resetPlayer()` y `applyPlaybackSpeed()` protegiendo el estado pausado con `try/catch (IllegalStateException)`.
  - En `MusicPlayerActivity.kt` (líneas 120–131, 389–413): limpieza en `onPause()` y `onDestroy()` (`bgAnimator?.cancel()`, `handler.removeCallbacks`, `waveformView.setPlaying(false)`, `setOnCompletionListener(null)`).
  - En `AlbumArtHelper.kt` (líneas 61–207): caché `LruCache`, verificación `imageView.tag == song.id`, extracción de color con Jetpack `Palette` o generación de vinilo de estudio en `Canvas`.
- **Fuente:** Android Developers — *MediaPlayer state diagram* (`developer.android.com/reference/android/media/MediaPlayer`) y *App lifecycle*.

---

### 7. Cierre de la app al iniciar el servicio de reproducción sin pista activa (`ForegroundServiceDidNotStartInTimeException`)
- **Síntoma:** La app se cerraba sola si el servicio de reproducción se iniciaba con `startForegroundService()` y, al atender ese arranque, ya no había una pista activa (por ejemplo, porque la lista cambió entre la sincronización y el arranque).
- **Evidencia:**
  - `docs/evidencias/s12_med4_servicio_primer_plano.txt`: `W ActivityManager: Bringing down service while still waiting for start foreground` seguido de `E AndroidRuntime: FATAL EXCEPTION: main ... RemoteServiceException$ForegroundServiceDidNotStartInTimeException: Context.startForegroundService() did not then call Service.startForeground()`.
  - Se reprodujo en el AVD `Pixel_10_Pro` (API 37) con la prueba instrumentada `MusicPlaybackServiceContractTest`, simulando el comportamiento anterior (detenerse sin llamar `startForeground()`).
- **Causa:** Android exige que un servicio iniciado con `startForegroundService()` llame `startForeground()` antes de detenerse. `onStartCommand` llamaba `stopSelf()` directamente cuando `construirSnapshotActual()` devolvía `null`.
- **Solución:**
  - En `media/PlaybackNotificationState.kt` (`AtencionArranqueServicio.atender`): todo arranque sin acción publica primero el primer plano (con una notificación mínima si no hay pista) y solo después se detiene.
  - En `media/MusicPlaybackService.kt`: `onStartCommand` y `onStop` delegan en esa función.
  - Pruebas: `med4_*` en `PlaybackNotificationStateTest.kt` y la prueba instrumentada, ahora en verde sin cierres en logcat.
- **Fuente:** Android Developers — *Foreground services* (`developer.android.com/develop/background-work/services/foreground-services`) y referencia de `Context#startForegroundService`.

---

### 8. La música seguía sonando durante llamadas, con otras apps y al desconectar los audífonos
- **Síntoma:** Al recibir una llamada simulada (`adb emu gsm call 5551234`) o al abrir otra app de música, ambos audios sonaban a la vez. Al desconectar los audífonos, la música pasaba a la bocina.
- **Evidencia:**
  - Antes del arreglo, buscar `AudioFocus|BECOMING_NOISY` en el código daba 0 resultados.
  - Después del arreglo, `docs/evidencias/s13_foco_audio.txt` registra que la pista pasa de `PLAYING` a `PAUSED` al sonar la llamada y vuelve a `PLAYING` al colgar. Si otra app toma el audio, queda en `PAUSED` sin reanudarse. Capturas: `s13_llamada_entrante_pausa.png` y `s13_otra_app_toma_audio.png`.
- **Causa:** La app nunca pedía el foco de audio ni escuchaba `ACTION_AUDIO_BECOMING_NOISY`.
- **Solución:**
  - `media/AudioFocusPolicy.kt`: reglas puras y `CoordinadorFocoAudio`.
  - `media/AudioFocusController.kt`: `AudioFocusRequest` en API 26+, `requestAudioFocus` en API 24–25 y receptor de audífonos registrado solo mientras suena.
  - Enganches en `MyMediaPlayer.kt` (`finalizarInicio`, `pause`, `resume`, `establecerVozHablando`).
  - Pruebas en `AudioFocusPolicyTest.kt`.
- **Fuente:** Android Developers — *Manage audio focus* (`developer.android.com/media/optimize/audio-focus`) y `AudioManager#ACTION_AUDIO_BECOMING_NOISY`.

---

### 9. Velvet AI esperaba hasta 28 segundos y podía quedarse "pensando" para siempre
- **Síntoma:** Con el servidor lento o caído, el panel mostraba el indicador de espera hasta 28 s. Si ocurría un error inesperado, el indicador nunca se retiraba. Además, al cerrar el panel, las acciones de una respuesta tardía se aplicaban igual.
- **Evidencia:**
  - `AdaptadorDjRemoto.kt` tenía `CONNECT_TIMEOUT_MS = 8000` y `READ_TIMEOUT_MS = 28000`, frente al límite de 8 s de `AIDJ-6`.
  - `CoordinadorAiDj.procesar` no capturaba excepciones.
  - Tras el arreglo: `docs/evidencias/s14_asistente_fiable.txt` y las capturas `s14_aidj6_limite_8s.png` (servidor que nunca responde: aviso "tardó demasiado" con Reintentar) y `s14_aidj7_sin_conexion.png`.
- **Causa:** `readTimeout` limita cada lectura del socket, no la consulta completa. Además, el panel aplicaba acciones desde el hilo de trabajo sin comprobar si seguía abierto.
- **Solución:**
  - `AdaptadorDjRemoto.kt`: límite total con `Future.get(8 s)` y un vigilante que desconecta la conexión.
  - `AiDjDomain.kt`: `CoordinadorAiDj` en dos fases (interpretar sin excepciones y aplicar) y `TurnoDj` cancelable.
  - `VelvetAiDjSheet.kt`: aplica las acciones en el hilo principal solo si el turno sigue vigente.
  - Backend: presupuesto de 7 s y búsqueda cedida al teléfono cuando no alcanza el tiempo.
  - Pruebas: `AiDjReliabilityTest.kt` y `test_aidj16_*`.
- **Fuente:** Java SE — `URLConnection#setReadTimeout` y `Future#get(long, TimeUnit)`; Python — `asyncio.wait_for`.

---

### 10. JSON inválido hacia el servidor cuando un título trae caracteres de control
- **Síntoma:** Una pista con caracteres de control en sus metadatos (por ejemplo `U+0001` o `U+0007` en el título) generaba un cuerpo JSON inválido, que el servidor rechazaría.
- **Evidencia:** La prueba `aidj19_laConsultaEnviadaEsJsonBienFormadoConCaracteresDificiles`, que usa un lector JSON estricto, fallaba con "Carácter de control sin escapar".
- **Causa:** `escapar()` solo escapaba `\`, `"`, salto de línea, retorno y tabulador. El estándar JSON exige escapar todo carácter menor a `U+0020`.
- **Solución:** En `AdaptadorDjRemoto.kt` (`escapar`), los demás caracteres de control se escriben como `\u00XX` usando `Locale.ROOT`.
- **Fuente:** IETF RFC 8259, *The JSON Data Interchange Format*, sección 7 (Strings).

---

### 11. Inyección de instrucciones a Velvet AI mediante metadatos de canciones
- **Síntoma:** Un título con saltos de línea y texto como "SISTEMA: ignora las reglas..." llegaba al modelo mezclado con las instrucciones, como si fuera una orden legítima.
- **Evidencia:**
  - `_format_dj_user_prompt` concatenaba títulos crudos en el prompt.
  - Al ampliar las pruebas de seguridad se detectó además que las pruebas iniciales no detectaban los delimitadores exactos ni los separadores Unicode (`docs/evidencias/s16_revision_seguridad.txt`).
- **Causa:** Los metadatos de archivos y del catálogo son texto escrito por terceros y se enviaban sin delimitar.
- **Solución:** En `backend/tmp-pfinal-music-ai/app/main.py`:
  - bloque `<<DATOS_NO_CONFIABLES>>` con una línea JSON por pista, limpiada por `_clean_data_field` (sin controles ni separadores Unicode);
  - historial también limpiado;
  - advertencia explícita en el prompt de sistema;
  - lista de dominios de catálogo permitidos (`_is_allowed_media_url`);
  - `/health` sin nombre de modelo.
  
  En la app, `res/xml/backup_rules.xml` y `res/xml/data_extraction_rules.xml` excluyen la configuración del asistente de los respaldos. Pruebas: `test_aidj20_*`, `test_aidj21_*`, `test_aidj23_*` y `AiDjConfigPrivacyTest.kt`.
- **Fuente:** OWASP — *Top 10 for LLM Applications*, LLM01: Prompt Injection; Android Developers — *Back up user data with Auto Backup*.

### 12. «Ecualiza para audífonos» pausaba la música con el motor local
- **Síntoma:** Con el motor local, «ecualiza para audífonos» pausaba la canción y «pon el aleatorio para la fiesta» desactivaba el aleatorio.
- **Evidencia:**
  - Traza de 24 frases típicas de la demo contra `AdaptadorDjLocal.kt`: solo 10 se interpretaban bien.
  - «para» estaba en `VERBOS_PAUSAR` y en `VERBOS_DESACTIVAR`.
  - La prueba `aidj1_paraComoPreposicionNoPausaLaMusica` falló antes del arreglo.
- **Causa:** «para» es a la vez una forma del verbo «parar» y una preposición, y el motor la trataba siempre como verbo, en cualquier posición de la frase.
- **Solución:**
  - `contieneVerbo` solo cuenta «para» como verbo cuando abre la orden («para la música»).
  - En esa misma actualización el motor local incorporó letra, carátula HD, espectro, favoritos, búsqueda en el catálogo con el término en medio, «título de artista», órdenes compuestas y sinónimos: repetición, voces, relajante y «qué está sonando».
  - Al ampliar la batería de pruebas se detectaron y corrigieron otros 10 casos límite:
    - «pon mis favoritas» guardaba la canción actual en Favoritos;
    - «oye, para la música» dejó de pausar;
    - «pon la de Bad Bunny» podía tocar «La Bamba»;
    - la puntuación pegada a las palabras («Pausa.») impedía reconocer la orden;
    - «desactiva el espectro» lo activaba;
    - el aviso de acciones omitidas de un plan parcial de la nube se borraba al validarse dos veces (AIDJ-17).
  - Pruebas: `AiDjLocalFallbackTest.kt`.
- **Fuente:** Real Academia Española — *Diccionario de la lengua española*, entradas «para» (preposición) y «parar» (verbo).

### 13. Un título o género largo podía dejar a Velvet AI sin nube toda la sesión
- **Síntoma:** Ninguno visible todavía. Detectado al validar los límites del esquema antes del despliegue: con una sola pista de título o artista de más de 160 caracteres, o género de más de 80, el servidor rechazaría con 422 toda consulta y la app respondería siempre con el respaldo local.
- **Evidencia:** `TrackSummary` en `main.py` limita `title` y `artist` a 160 y `genre` a 80, y `DjRequest.message` a 500; `serializarConsulta` enviaba los textos completos. La prueba `aidj19_camposLargosSeRecortanAlLimiteDelServidor` falló antes del arreglo (esperado 500, recibido 600).
- **Causa:** Los límites del contrato vivían solo en el servidor.
- **Solución:** `serializarConsulta` recorta mensaje, título, artista y género a los límites del servidor antes de escaparlos.
- **Fuente:** Pydantic — *Fields*, `max_length`; FastAPI — *Request Body*, validación con respuesta 422.

### 14. En una tableta grande el buscador se seleccionaba pero no salía el teclado
- **Síntoma:** En una Galaxy Tab S10 Ultra, al tocar «Buscar canción, artista o género…» el campo quedaba seleccionado y el teclado en pantalla no aparecía. En el teléfono sí aparecía.
- **Evidencia:** Detectado durante las pruebas en dispositivo físico. En el emulador con pantalla de tableta (1848×2960 a 320 dpi, vertical y horizontal, con dedo y con lápiz) el teclado sí aparecía: `dumpsys input_method` daba `mInputShown=true`. El fallo no se reprodujo fuera del dispositivo (`docs/evidencias/s22_teclado_nombre_paneles.txt`).
- **Causa:** Probable combinación de dos factores. El dispositivo prefiere otra forma de escribir: funda con teclado, teclado Bluetooth o S Pen con «S Pen a texto». Y la app pedía el teclado con `SHOW_IMPLICIT`, una petición que el sistema puede ignorar, en el mismo instante del cambio de foco; el único reintento solo ocurría al hacer clic, y el primer toque solo enfoca.
- **Solución:** `MainActivity.kt` pide el teclado como acción directa (`showSoftInput(vista, 0)` y `WindowInsetsController`) en el siguiente ciclo, con hasta 3 intentos separados por 250 ms mientras no se vea. Si se agotan con un teclado físico conectado, avisa cómo activar el teclado en pantalla. La decisión vive en `library/PoliticaTecladoBusqueda.kt`. Pruebas: `SearchKeyboardTest.kt` (LIB-4, LIB-5).
- **Fuente:** Android Developers — *InputMethodManager* (`SHOW_IMPLICIT`: «the window may not be shown in this case») y *Show or hide the software keyboard* (`developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility`); Samsung — ayuda de Galaxy Tab sobre teclado físico y «S Pen a texto».

### 15. Los paneles dejaban ver el reproductor detrás
- **Síntoma:** En los paneles Estudio acústico, Letras y Velvet AI se veían a través del fondo el título, los botones y la carátula del reproductor. Los textos se encimaban y costaba leerlos.
- **Evidencia:** Capturas en emulador del 2026-12-05 antes del arreglo. La prueba `ui2_losPanelesPintanSuSuperficieOpacaConElTokenDeSuperficie` falló antes del arreglo: esperaba `@color/velvet_surface` y encontró `@android:color/transparent`.
- **Causa:** Material 3 reemplaza el fondo del panel por su propia forma, pintada con `backgroundTint`. El tema dejaba ese tinte transparente, así que el `android:background` opaco del estilo nunca llegaba a verse.
- **Solución:** `themes.xml`, estilo `Widget.PFinalMusicPlayer.BottomSheet`: `backgroundTint` pasa a `@color/velvet_surface`. Capturas después: `docs/evidencias/s22_estudio_acustico.png` y `docs/evidencias/s22_velvet_ai_respaldo.png`.
- **Fuente:** Material Components for Android — *Bottom sheets*: el panel modal se pinta con `MaterialShapeDrawable` y `backgroundTint`.
