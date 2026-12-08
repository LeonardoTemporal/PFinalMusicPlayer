# Velvet — Reproductor de Música para Android (`PFinalMusicPlayer`)

Reproductor de audio para Android desarrollado en **Kotlin** con **Material 3**, **View Binding**, vistas personalizadas dibujadas sobre `Canvas` y sombreadores GPU. Combina la reproducción local de archivos del dispositivo (`MediaStore`) con estudio acústico de 5 bandas, visualización reactiva, letras sincronizadas, exploración de catálogo libre de derechos y un asistente musical (`Velvet AI`) capaz de operar en línea o con motor local sin conexión.

---

## Capturas de funcionamiento

| Biblioteca, nube y favoritos | Reproductor con disco animado | Estudio acústico (EQ 5 bandas) |
| :---: | :---: | :---: |
| <img src="docs/evidencias/s22_biblioteca.png" width="250" alt="Biblioteca, explorar nube y favoritos" /> | <img src="docs/evidencias/s22_reproductor.png" width="250" alt="Reproductor con funda, vinilo animado y espectro" /> | <img src="docs/evidencias/s22_estudio_acustico.png" width="250" alt="Estudio acústico con ecualización automática y 5 bandas" /> |
| **Asistente Velvet AI en línea** | **Respaldo local sin internet** | **Paleta dinámica y servicio activo** |
| <img src="docs/evidencias/s22_velvet_ai_nube.png" width="250" alt="Panel de Velvet AI ejecutando acciones combinadas" /> | <img src="docs/evidencias/s22_velvet_ai_respaldo.png" width="250" alt="Velvet AI en modo respaldo local sin conexión" /> | <img src="docs/evidencias/s12_reproduciendo_con_notificacion.png" width="250" alt="Reproductor con paleta dinámica adaptada y servicio en primer plano" /> |

### Interfaz adaptativa para tablets y pantallas grandes

<p align="center">
  <img src="docs/evidencias/s22_tableta_teclado.png" width="700" alt="Vista adaptativa de Velvet en tablet horizontal con teclado abierto" />
</p>

Incluye variantes dedicadas (`layout-land`, `layout-sw600dp`, `layout-sw600dp-land`) y escalones dimensionales (`sw600dp`, `sw800dp`, `sw960dp`) para tablets de gran formato.

---

## Funcionalidades principales

### Requisitos base cubiertos

| Área | Implementación verificada |
| :--- | :--- |
| **1. Consulta de biblioteca** | `MainActivity` y `RepositorioBibliotecaLocal` consultan `MediaStore.Audio.Media` fuera del hilo principal con cierre automático de `Cursor`, ordenación estable y desplazamiento fluido (`DiffUtil` en segundo plano). |
| **2. Estado vacío** | Si no hay música local disponible, se muestra el estado vacío con el mensaje `"No se encontraron canciones"` y acceso directo a la nube. |
| **3. Permisos por versión** | Selección automática según versión de Android: `READ_MEDIA_AUDIO` en Android 13+ (API 33+) y `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`) en Android 12 o anterior, sin bucles tras rechazo. |
| **4. Apertura e inicio inmediato** | Al tocar cualquier pista en `MusicAdapter` se inicia `MusicPlayerActivity` con el índice seleccionado y comienza la reproducción sin solapamientos. |
| **5. Navegación circular** | Botones Reproducir/Pausa, Siguiente y Anterior con desplazamiento circular seguro en los extremos de la lista, modo aleatorio (`isShuffle`) y repetición (`isRepeat`). |
| **6. Barra de progreso bidireccional** | `SeekBar` y onda interactiva sincronizados cada `200 ms`; permiten adelantar y retroceder mediante arrastre directo. |
| **7. Tiempos en formato tabular** | Reloj transcurrido y duración total en formato `mm:ss` (`fontFeatureSettings="tnum"`). |
| **8. Reproducción única (`Singleton`)** | `MyMediaPlayer` mantiene una única instancia de `MediaPlayer` compartida entre la biblioteca, el mini-reproductor flotante, el reproductor principal y `MusicPlaybackService`. |
| **9. Actualización en vivo** | Recarga automática de pistas en `onResume()` y gesto de actualización manual mediante `SwipeRefreshLayout`. |

### Funciones ampliadas y diseño propio

- **Identidad visual propia (`ui/`, `values/`)**: paleta nocturna de alto contraste basada en tokens (`colors.xml`), tipografía de títulos *Young Serif* (licencia SIL OFL 1.1) y ajuste automático de acento cromático extraído de cada carátula mediante `Palette` (`ContrasteVelvet`, contraste mínimo `4.5:1`).
- **Vinilo, onda y aurora en `Canvas` / GPU (`visualizer/`)**: `VinylDiscView` animado con destellos especulares, `AudioWaveformView` de 24 barras con modo suavizado o espectro FFT en tiempo real (`AndroidSpectrumEngine` / `Visualizer`) y fondo reactivo (`AuroraShaderView`).
- **Estudio acústico (`StudioSoundController`, `StudioSoundSheet`)**: ecualizador de 5 bandas, perfiles predefinidos (`Plano`, `Bajos`, `Rock`, `Pop`, `Vocal`, `Nocturno`), refuerzo de graves, control de velocidad (`0.75x`, `1.0x`, `1.25x`, `1.5x`) y **ecualización automática por género**.
- **Catálogo en la nube y búsqueda inteligente (`catalog/`)**: consulta paralela a fuentes abiertas y públicas (*Hearthis*, *Audius*, *Openverse / Jamendo*, *Internet Archive*, *Wikimedia Commons Audio*, más *iTunes* y *Deezer* para búsquedas específicas y carátulas HD), clasificación automática por género, caché local con vigencia de 30 minutos (`PrefsCacheCatalogoStore`) y ranking multipalabra tolerante (`BuscadorMusicalInteligente`) en cualquier orden entre título, artista y género.
- **Letras sincronizadas y colección (`lyrics/`, `collection/`)**: obtención y caché de letras sincronizadas `.lrc` (*LRCLIB* y *lyrics.ovh*) con seguimiento por tiempo de reproducción, carátulas HD personalizadas, favoritos y listas de reproducción persistentes.
- **Servicio multimedia y foco de audio (`media/`)**: servicio en primer plano (`MusicPlaybackService`) compatible con Android 8–17, pausa automática ante llamadas telefónicas, cesión de foco ante otras aplicaciones y pausa al desconectar audífonos (`ACTION_AUDIO_BECOMING_NOISY`).
- **Asistente musical híbrido (`dj/`)**: interpreta órdenes por texto o dictado de voz en el dispositivo mediante un motor local de reglas (`AdaptadorDjLocal`) y, de forma opcional, puede conectarse al servicio proxy FastAPI incluido en `backend/tmp-pfinal-music-ai/`.

---

## Documentación y entregables incluidos

- [**Bitácora de errores y depuración (`docs/bitacora_errores.md`)**](docs/bitacora_errores.md): registro técnico de 15 fallos detectados durante el desarrollo y su solución comprobada.
- [**Documento de entrega en PDF (`docs/Velvet_Como_funciona.pdf`)**](docs/Velvet_Como_funciona.pdf): explicación completa del funcionamiento, capturas, arquitectura y bitácora.
- [**Hoja resumen de presentación (`docs/Velvet_Hoja_Publico.pdf`)**](docs/Velvet_Hoja_Publico.pdf): infografía de 1 página para exposición.
- [**Evidencias y capturas (`docs/evidencias/`)**](docs/evidencias/): capturas de pantalla y registros de pruebas instrumentadas, foco de audio, seguridad y tablet.

---

## Estructura del proyecto

```text
PFinalMusicPlayer/
├── app/
│   └── src/
│       ├── main/java/com/example/pfinalmusicplayer/
│       │   ├── MainActivity.kt               # Biblioteca, explorador en la nube, favoritos y mini-reproductor
│       │   ├── MusicPlayerActivity.kt        # Pantalla principal de reproducción
│       │   ├── MyMediaPlayer.kt              # Singleton de reproducción y sincronización global
│       │   ├── StudioSoundController.kt      # Motor EQ de 5 bandas, graves y perfil automático por género
│       │   ├── VinylDiscView.kt              # Disco de vinilo dibujado en Canvas
│       │   ├── AudioWaveformView.kt          # Visualizador interactivo de 24 barras
│       │   ├── catalog/                      # Adaptadores públicos en paralelo, caché TTL y ranking semántico
│       │   ├── collection/                   # Favoritos y listas de reproducción locales
│       │   ├── dj/                           # Asistente híbrido Velvet AI (motor local y cliente HTTP opcional)
│       │   ├── library/                      # Repositorio MediaStore, DiffUtil en segundo plano y política de teclado
│       │   ├── lyrics/                       # Parser LRC, caché de letras y buscador de carátulas HD
│       │   ├── media/                        # Servicio en primer plano, foco de audio y receptor de audífonos
│       │   ├── player/                       # Colaboradores de visuales, carátulas HD y puente con el asistente
│       │   ├── ui/                           # Ajuste dinámico de contraste accesible (ContrasteVelvet)
│       │   └── visualizer/                   # Procesador FFT, sesión Visualizer y shader aurora GPU
│       ├── main/res/                         # Tokens (sw600dp/sw800dp/sw960dp), layouts responsivos y Young Serif
│       ├── test/                             # 132 pruebas unitarias JVM (JUnit 4)
│       └── androidTest/                      # Prueba instrumentada de contrato del servicio en primer plano
├── backend/
│   └── tmp-pfinal-music-ai/                  # Microservicio FastAPI opcional para el modo nube del asistente
├── docs/
│   ├── bitacora_errores.md                   # Bitácora técnica (15 entradas)
│   ├── Velvet_Como_funciona.pdf              # Documento técnico de entrega
│   ├── Velvet_Hoja_Publico.pdf               # Hoja de exposición (1 página)
│   └── evidencias/                           # Capturas y registros de verificación
├── gradle/libs.versions.toml                 # Catálogo de dependencias (AGP 9.4.1, Material 3, Palette, Coil)
└── README.md
```

---

## Requisitos técnicos y compilación

- **Android Studio** reciente con SDK de Android instalado (`minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`, `Java 11` en bytecode / Gradle con JDK 17+).
- **Dependencias principales**: AndroidX (`activity-ktx`, `appcompat`, `constraintlayout`, `core-ktx`, `dynamicanimation-ktx`, `palette-ktx`, `swiperefreshlayout`), Material 3, Coil y Shimmer.

### Compilar APK y ejecutar pruebas (Windows / PowerShell)

```powershell
# Ejecutar las 132 pruebas unitarias JVM
.\gradlew.bat testDebugUnitTest

# Ejecutar Android Lint (0 errores esperados)
.\gradlew.bat lintDebug

# Compilar el APK debug en app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat assembleDebug
```

> **Nota sobre compilación limpia:** Si no se definen las variables de entorno opcionales `VELVET_DJ_DEFAULT_URL` y `VELVET_DJ_DEFAULT_TOKEN`, el proyecto compila sin credenciales incrustadas (`""`) y el asistente funciona directamente con su motor local en el dispositivo.

### Cargar archivos MP3 en emulador o dispositivo físico

Los archivos de audio de prueba no se incluyen dentro del repositorio. Para transferir canciones al emulador o teléfono con USB depurable:

```powershell
adb push ".\ruta\a\tu_cancion.mp3" /sdcard/Music/
```

Después de copiar los archivos, desliza hacia abajo en **Mi biblioteca** o vuelve a abrir la pantalla para que `MediaStore` los muestre automáticamente.

### Backend opcional (`backend/tmp-pfinal-music-ai`)

El reproductor funciona al 100 % sin levantar el microservicio Python. Si deseas ejecutar de manera opcional el proxy FastAPI con pruebas locales:

```powershell
python -m pytest backend/tmp-pfinal-music-ai/tests -q
```

Las instrucciones para configurar variables de entorno y secretos locales fuera de Git se encuentran en [backend/tmp-pfinal-music-ai/secrets/README.md](backend/tmp-pfinal-music-ai/secrets/README.md).
