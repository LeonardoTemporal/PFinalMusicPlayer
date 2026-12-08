package com.example.pfinalmusicplayer

import java.io.Serializable

// Modelo serializable que representa una pista local de MediaStore o una muestra remota en línea
data class AudioModel(
    val ruta: String,
    val titulo: String,
    val duracion: String,
    val albumId: Long = 0L,
    val id: Long = 0L,
    val artista: String = "Artista desconocido",
    val genero: String = "",
    val caratulaUrl: String = "",
    val esRemota: Boolean = false,
    val licencia: String = ""
) : Serializable
