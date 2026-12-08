package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// Prueba de privacidad de configuración: la configuración del asistente no sale del teléfono
class AiDjConfigPrivacyTest {

    private val archivoConfig = "${PrefsConfigDjRemoto.NOMBRE_ARCHIVO}.xml"

    private fun recurso(ruta: String): File = listOf(File("src/main/$ruta"), File("app/src/main/$ruta"))
        .firstOrNull { it.exists() }
        ?: error("No se encontró $ruta desde ${File(".").absolutePath}")

    // Devuelve si dentro de la sección indicada hay una exclusión de la configuración del asistente
    private fun excluyeConfig(archivo: File, seccion: String): Boolean {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(archivo)
        val secciones = doc.getElementsByTagName(seccion)
        return (0 until secciones.length).any { i ->
            val exclusiones = (secciones.item(i) as Element).getElementsByTagName("exclude")
            (0 until exclusiones.length).any { j ->
                val e = exclusiones.item(j) as Element
                e.getAttribute("domain") == "sharedpref" && e.getAttribute("path") == archivoConfig
            }
        }
    }

    // AIDJ-22
    @Test
    fun aidj22_laConfiguracionDelAsistenteNoViajaEnRespaldosNiTransferencias() {
        val manifiesto = recurso("AndroidManifest.xml").readText()
        assertTrue(manifiesto.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifiesto.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))

        assertTrue(
            "Android 11 o menor: respaldo completo sin la configuración del asistente",
            excluyeConfig(recurso("res/xml/backup_rules.xml"), "full-backup-content")
        )
        val extraccion = recurso("res/xml/data_extraction_rules.xml")
        assertTrue("Android 12+: respaldo en la nube sin la configuración", excluyeConfig(extraccion, "cloud-backup"))
        assertTrue("Android 12+: transferencia sin la configuración", excluyeConfig(extraccion, "device-transfer"))
    }
}
