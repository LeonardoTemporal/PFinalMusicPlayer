package com.example.pfinalmusicplayer

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import androidx.core.content.ContextCompat
import androidx.palette.graphics.Palette
import com.example.pfinalmusicplayer.ui.ContrasteVelvet
import coil.Coil
import coil.request.ImageRequest
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

// Resultado completo de carátula: imagen decodificada o vinilo procedural junto con su paleta de color
data class CoverArtResult(
    val bitmap: Bitmap,
    val accentColor: Int,
    val ambientColor: Int,
    val isEmbedded: Boolean
)

// Helper asíncrono con caché LRU, extracción Palette y generación de vinilo de estudio
object AlbumArtHelper {

    private data class StudioPalette(
        val topLeft: Int,
        val bottomRight: Int,
        val accent: Int,
        val ambient: Int
    )

    private val studioPalettes = listOf(
        StudioPalette(0xFF134E4A.toInt(), 0xFF0F172A.toInt(), 0xFF22C55E.toInt(), 0xFF14352B.toInt()),
        StudioPalette(0xFF312E81.toInt(), 0xFF0F172A.toInt(), 0xFF818CF8.toInt(), 0xFF1E1F4B.toInt()),
        StudioPalette(0xFF78350F.toInt(), 0xFF18181B.toInt(), 0xFFF59E0B.toInt(), 0xFF3A2312.toInt()),
        StudioPalette(0xFF881337.toInt(), 0xFF181024.toInt(), 0xFFFB7185.toInt(), 0xFF3E1428.toInt()),
        StudioPalette(0xFF164E63.toInt(), 0xFF0B1324.toInt(), 0xFF22D3EE.toInt(), 0xFF123442.toInt()),
        StudioPalette(0xFF581C87.toInt(), 0xFF0D0E1A.toInt(), 0xFFC084FC.toInt(), 0xFF2D1648.toInt())
    )

    private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(4096, 24576)
    private val cache = object : LruCache<String, CoverArtResult>(maxCacheKb) {
        override fun sizeOf(key: String, value: CoverArtResult): Int = value.bitmap.byteCount / 1024
    }

    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun loadCover(
        context: Context,
        song: AudioModel,
        sizePx: Int,
        imageView: ImageView,
        onPaletteReady: ((accent: Int, ambient: Int) -> Unit)? = null
    ) {
        imageView.tag = song.id
        imageView.setPadding(0, 0, 0, 0)
        val cacheKey = "${song.id}_$sizePx"

        cache.get(cacheKey)?.let { cached ->
            imageView.setImageBitmap(cached.bitmap)
            onPaletteReady?.invoke(cached.accentColor, cached.ambientColor)
            return
        }

        val appContext = context.applicationContext
        val remoteUrl = song.caratulaUrl.trim()
        if (song.esRemota && !hasCustomCover(appContext, song) && remoteUrl.startsWith("https://", ignoreCase = true)) {
            val fallback = createVinylCoverResult(song, sizePx)
            imageView.setImageBitmap(fallback.bitmap)
            onPaletteReady?.invoke(fallback.accentColor, fallback.ambientColor)

            val request = ImageRequest.Builder(appContext)
                .data(remoteUrl)
                .size(sizePx, sizePx)
                .allowHardware(false)
                .crossfade(260)
                .target(
                    onSuccess = { drawable ->
                        val bmp = (drawable as? BitmapDrawable)?.bitmap
                        if (bmp != null && imageView.tag == song.id) {
                            executor.execute {
                                val res = extractPaletteResult(appContext, bmp)
                                cache.put(cacheKey, res)
                                mainHandler.post {
                                    if (imageView.tag == song.id) {
                                        imageView.setImageDrawable(drawable)
                                        onPaletteReady?.invoke(res.accentColor, res.ambientColor)
                                    }
                                }
                            }
                        } else if (imageView.tag == song.id) {
                            imageView.setImageDrawable(drawable)
                        }
                    },
                    onError = {
                        // Se conserva la carátula de estudio ya mostrada sin guardarla: la próxima vez se reintenta (CAT-7)
                    }
                )
                .build()
            Coil.imageLoader(appContext).enqueue(request)
            return
        }

        executor.execute {
            val embedded = decodeEmbeddedBitmap(appContext, song, sizePx)
            val result = if (embedded != null) {
                extractPaletteResult(appContext, embedded)
            } else {
                createVinylCoverResult(song, sizePx)
            }

            cache.put(cacheKey, result)

            mainHandler.post {
                if (imageView.tag == song.id) {
                    imageView.setPadding(0, 0, 0, 0)
                    imageView.setImageBitmap(result.bitmap)
                    onPaletteReady?.invoke(result.accentColor, result.ambientColor)
                }
            }
        }
    }

    // Extrae colores vibrantes y ambientales reales de una portada embebida mediante Jetpack Palette
    private fun extractPaletteResult(context: Context, bitmap: Bitmap): CoverArtResult {
        val palette = Palette.from(bitmap).generate()
        val rawAccent = palette.getVibrantColor(
            palette.getLightVibrantColor(ContextCompat.getColor(context, R.color.velvet_accent))
        )
        val rawAmbient = palette.getDarkVibrantColor(
            palette.getDarkMutedColor(
                palette.getDominantColor(0xFF1A2A24.toInt())
            )
        )
        val ambient = darkenColor(rawAmbient, 0.65f)
        // El acento de la portada se aclara lo necesario para leerse sobre el fondo y el ambiente (UI-1)
        val accent = ContrasteVelvet.acentoLegible(
            rawAccent,
            ContextCompat.getColor(context, R.color.velvet_bg),
            ambient
        )
        return CoverArtResult(bitmap, accent, ambient, isEmbedded = true)
    }

    // Genera una carátula estilo vinilo de estudio armónica cuando el archivo MP3 no incluye carátula
    private fun createVinylCoverResult(song: AudioModel, sizePx: Int): CoverArtResult {
        val safeSize = sizePx.coerceIn(96, 512)
        val paletteIdx = abs((song.titulo + song.artista).hashCode()) % studioPalettes.size
        val scheme = studioPalettes[paletteIdx]

        val bitmap = createBitmap(safeSize, safeSize)
        val canvas = Canvas(bitmap)
        val s = safeSize.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, s, s,
                scheme.topLeft, scheme.bottomRight,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, s, s, bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                s * 0.5f, s * 0.5f, s * 0.48f,
                adjustAlpha(scheme.accent, 95),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.48f, glowPaint)

        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCC0D0E1A.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.37f, discPaint)

        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x26FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = (s * 0.008f).coerceAtLeast(1f)
        }
        for (factor in floatArrayOf(0.34f, 0.29f, 0.24f, 0.19f)) {
            canvas.drawCircle(s * 0.5f, s * 0.5f, s * factor, groovePaint)
        }

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = scheme.accent
            style = Paint.Style.FILL
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.13f, labelPaint)

        val spindlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0D0E1A.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.042f, spindlePaint)

        return CoverArtResult(bitmap, scheme.accent, scheme.ambient, isEmbedded = false)
    }

    // Devuelve portada ya decodificada en memoria si está disponible sin bloquear el hilo principal
    fun peekCachedBitmap(songId: Long): Bitmap? =
        cache.get("${songId}_512")?.bitmap
            ?: cache.snapshot().entries.firstOrNull { it.key.startsWith("${songId}_") }?.value?.bitmap

    // Clave estable de archivo para portadas HD personalizadas o portadas remotas en caché
    private fun coverStorageKey(song: AudioModel): String =
        if (song.id != 0L) song.id.toString() else "p_${abs(song.ruta.hashCode())}"

    private fun customCoverFile(context: Context, song: AudioModel): File =
        File(File(context.applicationContext.cacheDir, "hd_covers"), "${coverStorageKey(song)}.jpg")

    private fun evictSongFromMemory(songId: Long) {
        cache.snapshot().keys
            .filter { it.startsWith("${songId}_") }
            .forEach { cache.remove(it) }
    }

    // Indica si la pista tiene una carátula HD descargada que puede revertirse a la original
    fun hasCustomCover(context: Context, song: AudioModel): Boolean =
        customCoverFile(context, song).exists()

    // Elimina la carátula HD aplicada y limpia la caché en memoria para restaurar la original
    fun clearCustomCover(context: Context, song: AudioModel): Boolean {
        val file = customCoverFile(context, song)
        val removed = if (file.exists()) file.delete() else false
        evictSongFromMemory(song.id)
        return removed
    }

    // Guarda una carátula HD enriquecida en cacheDir y limpia la caché en memoria de esa pista
    fun saveCustomCover(context: Context, song: AudioModel, bitmap: Bitmap) {
        val file = customCoverFile(context, song)
        file.parentFile?.let { if (!it.exists()) it.mkdirs() }
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            evictSongFromMemory(song.id)
        } catch (_: Exception) {
        }
    }

    fun saveCustomCover(context: Context, songId: Long, bitmap: Bitmap) {
        saveCustomCover(context, AudioModel(ruta = "", titulo = "", duracion = "0", id = songId), bitmap)
    }

    private fun decodeCustomCoverFile(context: Context, song: AudioModel, sizePx: Int): Bitmap? {
        val file = customCoverFile(context, song)
        if (!file.exists()) return null
        return try {
            decodeSampledBitmap(file.readBytes(), sizePx, sizePx)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeRemoteCover(context: Context, song: AudioModel, sizePx: Int): Bitmap? {
        val remoteUrl = song.caratulaUrl.trim()
        if (!remoteUrl.startsWith("https://", ignoreCase = true)) return null
        val dir = File(context.applicationContext.cacheDir, "remote_covers")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "${coverStorageKey(song)}.jpg")
        val bytes = try {
            if (file.exists() && file.length() > 0L) {
                file.readBytes()
            } else {
                downloadImageBytes(remoteUrl)?.also { downloaded ->
                    FileOutputStream(file).use { it.write(downloaded) }
                }
            }
        } catch (_: Exception) {
            null
        } ?: return null
        return decodeSampledBitmap(bytes, sizePx, sizePx)
    }

    private fun downloadImageBytes(urlStr: String): ByteArray? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4000
            readTimeout = 4000
            setRequestProperty("User-Agent", "PFinalMusicPlayer/1.0")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > 2_500_000) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeEmbeddedBitmap(context: Context, song: AudioModel, sizePx: Int): Bitmap? {
        decodeCustomCoverFile(context, song, sizePx)?.let { return it }

        if (song.esRemota) {
            return decodeRemoteCover(context, song, sizePx)
        }

        val contentUri: Uri? = if (song.id > 0L) {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
        } else {
            null
        }

        val retriever = MediaMetadataRetriever()
        try {
            if (contentUri != null) {
                retriever.setDataSource(context, contentUri)
            } else if (song.ruta.isNotBlank() && !song.ruta.startsWith("https://", ignoreCase = true)) {
                retriever.setDataSource(song.ruta)
            }

            val embedded = retriever.embeddedPicture
            if (embedded != null) {
                decodeSampledBitmap(embedded, sizePx, sizePx)?.let { return it }
            }
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && contentUri != null) {
            try {
                return context.contentResolver.loadThumbnail(contentUri, Size(sizePx, sizePx), null)
            } catch (_: Exception) {
            }
        }

        return decodeRemoteCover(context, song, sizePx)
    }

    private fun decodeSampledBitmap(data: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)

        var inSampleSize = 1
        val halfHeight = options.outHeight / 2
        val halfWidth = options.outWidth / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }

        options.inJustDecodeBounds = false
        options.inSampleSize = inSampleSize
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private fun darkenColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun adjustAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
