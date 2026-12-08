Descripción
Vas a desarrollar en Android Studio (Java) una aplicación que reproduzca los archivos de música guardados en el dispositivo. El punto de partida es el mapa mental adjunto, que contiene la estructura de la app: layouts XML, clases Java y permisos.

Importante: el mapa mental es una guía y no un código para copiar y pegar. Puede tener errores, omisiones o instrucciones que no funcionan en las versiones actuales de Android. Parte del reto es que pruebes la app, detectes los problemas, investigues la causa y los resuelvas.

Objetivos de aprendizaje
Aplicar el manejo de permisos en tiempo de ejecución en distintas versiones de Android.
Consultar archivos multimedia del sistema mediante MediaStore.
Implementar listas dinámicas con RecyclerView y un adaptador.
Controlar la reproducción de audio con MediaPlayer y el patrón de diseño Singleton.
Comprender el ciclo de vida de una Activity.
Desarrollar habilidades de depuración con Logcat, el depurador y la documentación oficial.
Requisitos funcionales (obligatorios)
Lista de canciones: la pantalla principal muestra todas las canciones del dispositivo, y la lista permite hacer scroll.
Mensaje sin canciones: si no hay música en el dispositivo, aparece el mensaje "No se encontraron canciones".
Permisos: la app solicita el permiso adecuado y funciona correctamente en Android 12 o anterior y en Android 13 o superior.
Reproductor: al tocar una canción se abre la pantalla del reproductor y la canción empieza a sonar.
Controles: los botones Reproducir/Pausa, Siguiente y Anterior funcionan correctamente, incluso en la primera y en la última canción de la lista.
Barra de progreso: el SeekBar avanza mientras suena la canción y permite adelantarla o atrasarla.
Tiempos: se muestran el tiempo transcurrido (que avanza) y la duración total (fija) en formato mm:ss.
Una sola reproducción: nunca deben sonar dos canciones al mismo tiempo, aunque el usuario regrese a la lista y elija otra.
Actualización: si se agregan canciones nuevas al dispositivo, deben aparecer al volver a la app sin tener que reinstalarla.
Requisitos de mejora (puntos extra / diseño)
Mostrar la portada del álbum en la lista y en el reproductor, con una imagen por defecto cuando la canción no tenga portada.
Hacer que el título de la canción se desplace horizontalmente si es muy largo.
Dar a la app un diseño propio (colores, íconos, tipografía) con buen contraste y legibilidad.
Cualquier funcionalidad adicional: modo aleatorio, repetir, búsqueda, etc.
Bitácora de errores (obligatoria)
Registra cada problema que encuentres durante el desarrollo. Para cada uno incluye:

Síntoma: qué pasaba (error de compilación, la app se cerraba, comportamiento incorrecto…).
Evidencia: captura de pantalla del error o del mensaje en Logcat.
Causa: por qué ocurría.
Solución: qué cambiaste y en qué archivo o línea.
Fuente: dónde encontraste la solución (documentación oficial de Android, foro, etc.).
La bitácora vale tanto como la funcionalidad, porque lo que se evalúa es el proceso de depuración, no solo el resultado.

Entregables
Proyecto de Android Studio: carpeta comprimida en .zip o enlace a un repositorio de GitHub.
Bitácora de errores en PDF.
Video demostrativo de máximo 3 minutos que muestre:
la app funcionando en un emulador o dispositivo,
cada uno de los requisitos funcionales,
la versión de Android del dispositivo utilizado.
Reflexión final (media cuartilla, dentro del PDF): ¿qué fue lo más difícil? ¿Qué aprendiste sobre las diferencias entre versiones de Android?
Indicaciones técnicas
Lenguaje: Java.
Los archivos MP3 no se agregan al proyecto: deben estar guardados en el emulador o en el teléfono. Investiga cómo transferirlos.
Revisa Logcat constantemente; ahí está la mayoría de las pistas.
Criterios de evaluación
Requisitos funcionales (1 a 9): 40%
Bitácora de errores: 25%
Diseño e interfaz: 15%
Organización y legibilidad del código (nombres claros, comentarios): 10%
Video y reflexión final: 10%
Mejoras adicionales: hasta +10% extra