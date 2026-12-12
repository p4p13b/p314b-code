package space.p314b.tallercito

import android.content.ContextWrapper
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pruebas de la memoria local de la app (Almacen, en Datos.kt), en la JVM. */
class AlmacenTest {
    private val dir: File = Files.createTempDirectory("tallercito").toFile()
    private val ctx = object : ContextWrapper(null) { override fun getFilesDir() = dir }
    private fun almacen() = Almacen(ctx)

    @Test fun guardaYLeeLosBorradores() {
        val a = almacen()
        val b = Borrador(titulo = "Nota", partes = listOf(Parte(html = "<p>hola</p>")), anclas = listOf(Ancla("tramo", 0, "obra", "Obra")), cuaderno = "c1",
            versos = listOf(Verso(t = "verso", x = 2f)), topes = listOf(0f, 4f))
        a.guardarBorradores(listOf(b)); a.esperar()
        val l = almacen().borradores()
        assertEquals(listOf(b), l)
    }

    @Test fun unArchivoIlegibleNoSePierdeAlVolverAGuardar() {
        val a = almacen()
        a.guardarBorradores(listOf(Borrador(titulo = "Primera"))); a.esperar()
        a.guardarBorradores(listOf(Borrador(titulo = "Primera"), Borrador(titulo = "Segunda"))); a.esperar()
        File(dir, "borradores.json").writeText("[{\"titulo\": \"cortado a la mit")   // p. ej. el celular se apagó escribiendo
        val l = almacen().borradores()
        assertEquals(listOf("Primera"), l.map { it.titulo }, "abre la copia anterior (.bak)")
        a.guardarBorradores(l); a.esperar()
        val rotos = dir.listFiles()!!.filter { it.name.startsWith("borradores.json.roto-") }
        assertEquals(1, rotos.size, "el archivo ilegible queda guardado aparte, no se pisa")
        assertTrue(rotos[0].readText().contains("cortado a la mit"))
    }

    @Test fun sinCopiaAnteriorDevuelveVacioPeroGuardaElArchivoRoto() {
        File(dir, "borradores.json").writeText("{roto")
        assertEquals(emptyList(), almacen().borradores())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("borradores.json.roto-") })
    }

    @Test fun lasVersionesGuardanHasta40() {
        val a = almacen()
        var b = Borrador(titulo = "v")
        repeat(45) { k -> b = b.copy(modificado = java.time.Instant.parse("2026-01-01T00:00:00Z").plusSeconds(k * 700L).toString()); a.guardarVersion(b) }
        a.esperar()
        assertEquals(40, a.versiones(b.id).size)
    }

    @Test fun elBorradorQueSeSubeLlevaLosCamposQueLeeElBuzon() {
        val b = Borrador(titulo = "T", destino = Destino("existente", "obra", "Obra"))
        val o: JSONObject = b.paraSubir().json().put("idLocal", b.id)
        // worker/tallercito.js, limpiarBorrador: idLocal, titulo, partes[].titulo/html/origen, destino, anclas, creado, modificado
        for (k in listOf("idLocal", "titulo", "partes", "destino", "creado", "modificado")) assertTrue(o.has(k), "falta $k")
        assertEquals("existente", o.getJSONObject("destino").getString("tipo"))
    }
}
