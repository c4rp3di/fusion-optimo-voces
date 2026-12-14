package com.optimo.voces

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Lo que el estudio (HTML en un WebView) puede pedirle a la app. Solo se carga contenido propio (assets), nunca una web
 * externa, y las direcciones externas se abren fuera. Los métodos devuelven JSON (o "ok"/"error:...") al instante;
 * lo lento (sintetizar, grabar, exportar) se hace en un hilo y avisa con eventos: window.alEvento(nombre, json).
 */
class Puente(private val act: MainActivity, private val web: WebView) {
    private val ui = Handler(Looper.getMainLooper())
    private val grab = Grabador()
    private val ds = Dataset(File(act.filesDir, "dataset"))
    @Volatile private var grabando = false
    @Volatile private var cancelarPrueba = false
    private var grabIdx = -1
    private var grabTexto = ""

    // ------------------------------------------------------------------ eventos hacia el HTML

    fun emitir(evento: String, datos: JSONObject) {
        val js = "window.alEvento&&window.alEvento(" + JSONObject.quote(evento) + "," + JSONObject.quote(datos.toString()) + ")"
        ui.post { web.evaluateJavascript(js, null) }
    }

    private fun instalada(paquete: String): Boolean = try {
        act.packageManager.getPackageInfo(paquete, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    // ------------------------------------------------------------------ estado y perfiles

    @JavascriptInterface
    fun estado(): String {
        val o = JSONObject()
        o.put("version", try { act.packageManager.getPackageInfo(act.packageName, 0).versionName } catch (e: Exception) { "" })
        val ps = JSONArray()
        for (p in Almacen.perfiles()) ps.put(Almacen.aJson(p))
        o.put("perfiles", ps)
        o.put("activo", Almacen.activoId())
        val ms = JSONArray()
        for ((pk, nombre) in Motor.motoresInstalados(act)) ms.put(JSONObject().put("pkg", pk).put("nombre", nombre))
        o.put("motores", ms)
        o.put("motorBase", Motor.paquete)
        o.put("motorEstado", Motor.estado())
        o.put("motorDefecto", Settings.Secure.getString(act.contentResolver, "tts_default_synth") ?: "")
        o.put("miPaquete", act.packageName)
        val mods = JSONArray()
        for (m in Modelos.lista()) mods.put(m)
        o.put("modelos", mods)
        o.put("optimo", instalada("com.optimo.navegador"))
        return o.toString()
    }

    @JavascriptInterface
    fun guardarPerfil(json: String): String = try {
        Almacen.guardar(Almacen.deJson(JSONObject(json))); "ok"
    } catch (e: Exception) { "error:" + e.message }

    @JavascriptInterface
    fun borrarPerfil(id: String): String { Almacen.borrar(id); return "ok" }

    @JavascriptInterface
    fun activarPerfil(id: String): String { Almacen.fijarActivo(id); return "ok" }

    @JavascriptInterface
    fun elegirMotor(paquete: String): String {
        Almacen.fijarMotorBase(paquete)
        Motor.asegurar(act)
        return "ok"
    }

    /** Voces del motor base para un idioma; responde con el evento "vocesBase". */
    @JavascriptInterface
    fun vocesBase(idioma: String): String {
        Thread {
            val a = JSONArray()
            for (v in Motor.vocesBase(idioma)) {
                a.put(
                    JSONObject().put("name", v.name).put("locale", v.locale.toLanguageTag())
                        .put("calidad", v.quality).put("red", v.isNetworkConnectionRequired)
                )
            }
            emitir("vocesBase", JSONObject().put("voces", a))
        }.start()
        return "ok"
    }

    // ------------------------------------------------------------------ probar una voz

    /** Sintetiza [texto] con el perfil dado y lo reproduce. Eventos "prueba": sintetizando | sonando | fin | error. */
    @JavascriptInterface
    fun probar(perfilJson: String, texto: String, idioma: String): String {
        val perfil = try { Almacen.deJson(JSONObject(perfilJson)) } catch (e: Exception) { return "error:perfil" }
        cancelarPrueba = false
        Reproductor.parar()
        Thread {
            emitir("prueba", JSONObject().put("estado", "sintetizando"))
            val loc = Locale.forLanguageTag(idioma.ifEmpty { "es-ES" })
            val trozos = ArrayList<FloatArray>()
            var fm = 0
            val hubo = Sintesis.generar(texto, loc, perfil, 1f, 1f, { cancelarPrueba }) { f, x ->
                fm = f
                trozos.add(x)
                true
            }
            if (cancelarPrueba) {
                emitir("prueba", JSONObject().put("estado", "fin"))
            } else if (!hubo || fm == 0) {
                val msg = if (perfil.modelo.isNotEmpty() && Neuronal.ultimoError.isNotEmpty()) Neuronal.ultimoError else when (Motor.estado()) {
                    "ninguno" -> "No hay ningún motor de voz base instalado (instala Voz de Google u otro)."
                    "error" -> "El motor base no arrancó. Elige otro en Ajustes."
                    else -> "No se pudo generar la voz (¿idioma no disponible en el motor base?)."
                }
                emitir("prueba", JSONObject().put("estado", "error").put("msg", msg))
            } else {
                var total = 0
                for (t in trozos) total += t.size
                val todo = FloatArray(total)
                var o = 0
                for (t in trozos) { System.arraycopy(t, 0, todo, o, t.size); o += t.size }
                emitir("prueba", JSONObject().put("estado", "sonando"))
                Reproductor.reproducir(fm, todo) { emitir("prueba", JSONObject().put("estado", "fin")) }
            }
        }.start()
        return "ok"
    }

    @JavascriptInterface
    fun parar(): String {
        cancelarPrueba = true
        Reproductor.parar()
        return "ok"
    }

    // ------------------------------------------------------------------ frases y dataset

    private fun frasesBase(): List<String> {
        return try {
            act.assets.open("frases/es.txt").bufferedReader(Charsets.UTF_8).readLines()
                .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        } catch (e: Exception) { emptyList() }
    }

    private fun frasesPropias(): List<String> =
        Almacen.frasesPropias().lines().map { it.trim() }.filter { it.isNotEmpty() }

    @JavascriptInterface
    fun frases(): String {
        val o = JSONObject()
        o.put("base", JSONArray(frasesBase()))
        o.put("propias", JSONArray(frasesPropias()))
        return o.toString()
    }

    @JavascriptInterface
    fun frasesPropiasTexto(): String = Almacen.frasesPropias()

    @JavascriptInterface
    fun guardarFrasesPropias(texto: String): String { Almacen.guardarFrasesPropias(texto); return "ok" }

    @JavascriptInterface
    fun datasetEstado(): String {
        val o = JSONObject()
        val a = JSONArray()
        for (g in ds.listar()) a.put(JSONObject().put("idx", g.idx).put("seg", g.segundos.toDouble()))
        o.put("grabadas", a)
        o.put("minutos", ds.minutos().toDouble())
        return o.toString()
    }

    /** Empieza a grabar la frase número [idx]. Devuelve "ok", "permiso" (se ha pedido; el evento "permiso" avisa) o "error:...". */
    @JavascriptInterface
    fun grabarIniciar(idx: Int, texto: String): String {
        if (grabando) return "error:Ya se está grabando."
        if (!act.tienePermisoMic()) {
            ui.post { act.pedirPermisoMic() }
            return "permiso"
        }
        Reproductor.parar()
        val e = grab.iniciar()
        if (e.isNotEmpty()) return "error:$e"
        grabando = true
        grabIdx = idx
        grabTexto = texto
        Thread {
            while (grabando) {
                emitir("nivel", JSONObject().put("v", grab.nivel.toDouble()).put("pico", grab.pico.toDouble()))
                try { Thread.sleep(70) } catch (ex: InterruptedException) { }
            }
        }.start()
        return "ok"
    }

    /** Para, prepara (22,05 kHz, recorte, nivel) y guarda. Responde con el evento "grabada". */
    @JavascriptInterface
    fun grabarParar(): String {
        if (!grabando) return "error:No se estaba grabando."
        grabando = false
        val idx = grabIdx
        val texto = grabTexto
        Thread {
            val crudo = grab.parar()
            val prep = AudioUtil.prepararGrabacion(crudo)
            if (prep.guardable) ds.guardar(idx, texto, prep)
            emitir(
                "grabada",
                JSONObject().put("idx", idx).put("seg", prep.segundos.toDouble()).put("pico", prep.pico.toDouble())
                    .put("aviso", prep.aviso).put("guardada", prep.guardable)
                    .put("minutos", ds.minutos().toDouble())
            )
        }.start()
        return "ok"
    }

    @JavascriptInterface
    fun escuchar(idx: Int): String {
        Thread {
            val p = ds.leer(idx)
            if (p != null) Reproductor.reproducir(p.fm, p.datos) { emitir("prueba", JSONObject().put("estado", "fin")) }
        }.start()
        return "ok"
    }

    @JavascriptInterface
    fun borrarGrabacion(idx: Int): String { ds.borrar(idx); return "ok" }

    @JavascriptInterface
    fun exportarDataset(): String {
        if (ds.listar().isEmpty()) return "error:Todavía no hay grabaciones."
        ui.post { act.pedirDestinoZip() }
        return "ok"
    }

    /** Lo llama MainActivity cuando el usuario ya eligió dónde guardar el ZIP. */
    fun escribirZip(uri: android.net.Uri) {
        Thread {
            try {
                val salida = act.contentResolver.openOutputStream(uri)
                if (salida == null) throw IllegalStateException("No se pudo abrir el archivo de destino")
                salida.use { ds.exportarZip(it) { t -> Fonemas.fonemizar(t) } }
                emitir("exportado", JSONObject().put("ok", true).put("msg", "Dataset guardado."))
            } catch (e: Exception) {
                emitir("exportado", JSONObject().put("ok", false).put("msg", "No se pudo guardar: " + e.message))
            }
        }.start()
    }

    // ------------------------------------------------------------------ modelos neuronales

    @JavascriptInterface
    fun importarModelo(): String { ui.post { act.pedirModelos() }; return "ok" }

    @JavascriptInterface
    fun borrarModelo(id: String): String { Modelos.borrar(id); return "ok" }

    /** Los fonemas que la app saca de un texto (sirve para comprobar la pronunciación). */
    @JavascriptInterface
    fun fonemas(texto: String): String = Fonemas.fonemizar(texto)

    /** Lo llama MainActivity cuando el usuario eligió los archivos del modelo. */
    fun copiarModelos(uris: List<android.net.Uri>) {
        Thread {
            val r = Modelos.importar(uris)
            emitir("modeloImportado", JSONObject().put("ok", r.first).put("msg", r.second))
        }.start()
    }

    // ------------------------------------------------------------------ salidas de la app

    @JavascriptInterface
    fun abrirUrl(url: String, enOptimo: Boolean): String {
        if (!url.startsWith("https://")) return "error:solo https"
        ui.post { act.abrirUrl(url, enOptimo) }
        return "ok"
    }

    @JavascriptInterface
    fun ajustesVozSistema(): String {
        ui.post { act.abrirAjustesVoz() }
        return "ok"
    }

    /** Al cerrar la actividad: soltar micrófono y altavoz. */
    fun cerrar() {
        cancelarPrueba = true
        Reproductor.parar()
        if (grabando) { grabando = false; try { grab.parar() } catch (e: Exception) { } }
    }
}
