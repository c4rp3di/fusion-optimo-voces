package com.optimo.voces

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * El motor de voz "base": otro motor del sistema (Google, Samsung, Xiaomi...) que genera el habla en bruto con
 * synthesizeToFile. Optimo Voces le añade encima los ajustes y efectos del perfil. Nunca se elige a sí mismo.
 */
object Motor {
    private var app: Context? = null
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var listo = CountDownLatch(1)
    @Volatile private var iniciado = false
    @Volatile private var funciona = false
    @Volatile var paquete: String = ""
        private set

    private val candado = Any()
    private val esperas = ConcurrentHashMap<String, CountDownLatch>()
    private val errores: MutableSet<String> = Collections.synchronizedSet(HashSet<String>())
    private var contador = 0L

    private val escucha = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) { if (utteranceId != null) esperas[utteranceId]?.countDown() }
        override fun onError(utteranceId: String?) { fallo(utteranceId) }
        override fun onError(utteranceId: String?, errorCode: Int) { fallo(utteranceId) }
    }

    private fun fallo(id: String?) {
        if (id == null) return
        errores.add(id)
        esperas[id]?.countDown()
    }

    // ------------------------------------------------------------------ motores instalados

    /** Motores de voz del sistema (paquete, nombre), sin contar este. Necesita la <queries> del manifiesto. */
    fun motoresInstalados(c: Context): List<Pair<String, String>> {
        val pm = c.packageManager
        val lista = pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        val out = ArrayList<Pair<String, String>>()
        for (r in lista) {
            val si = r.serviceInfo ?: continue
            if (si.packageName == c.packageName) continue
            if (out.any { it.first == si.packageName }) continue
            out.add(Pair(si.packageName, r.loadLabel(pm).toString()))
        }
        return out
    }

    private fun elegirPaquete(c: Context): String {
        val instalados = motoresInstalados(c)
        val elegido = Almacen.motorBase()
        if (elegido.isNotEmpty() && instalados.any { it.first == elegido }) return elegido
        for (p in listOf("com.google.android.tts", "com.samsung.SMT", "com.xiaomi.mibrain.speech")) {
            if (instalados.any { it.first == p }) return p
        }
        return instalados.firstOrNull()?.first ?: ""
    }

    // ------------------------------------------------------------------ ciclo de vida

    /** Arranca (o reinicia si cambió la elección) el motor base. Seguro de llamar muchas veces. */
    @Synchronized
    fun asegurar(c: Context) {
        app = c.applicationContext
        val pk = elegirPaquete(c.applicationContext)
        if (iniciado && pk == paquete) return
        crear(pk)
    }

    @Synchronized
    private fun crear(pk: String) {
        val viejo = tts
        tts = null
        funciona = false
        iniciado = true
        paquete = pk
        val latch = CountDownLatch(1)
        listo = latch
        val contexto = app
        Handler(Looper.getMainLooper()).post {
            try { viejo?.shutdown() } catch (e: Exception) { }
            if (pk.isEmpty() || contexto == null) {
                latch.countDown()
            } else {
                try {
                    var nuevo: TextToSpeech? = null
                    nuevo = TextToSpeech(contexto, { estado ->
                        if (estado == TextToSpeech.SUCCESS) {
                            nuevo?.setOnUtteranceProgressListener(escucha)
                            funciona = true
                        }
                        latch.countDown()
                    }, pk)
                    tts = nuevo
                } catch (e: Exception) {
                    latch.countDown()
                }
            }
        }
    }

    /** "ninguno" (no hay motor base instalado), "iniciando", "ok" o "error". */
    fun estado(): String {
        if (!iniciado) return "iniciando"
        if (paquete.isEmpty()) return "ninguno"
        if (listo.count > 0L) return "iniciando"
        return if (funciona) "ok" else "error"
    }

    private fun esperar(ms: Long): Boolean {
        return try { listo.await(ms, TimeUnit.MILLISECONDS) && funciona } catch (e: InterruptedException) { false }
    }

    // ------------------------------------------------------------------ consultas

    /** Disponibilidad de un idioma en el motor base (valores TextToSpeech.LANG_*). */
    fun disponible(loc: Locale): Int {
        if (!esperar(8000)) return TextToSpeech.LANG_NOT_SUPPORTED
        val t = tts ?: return TextToSpeech.LANG_NOT_SUPPORTED
        return try { t.isLanguageAvailable(loc) } catch (e: Exception) { TextToSpeech.LANG_NOT_SUPPORTED }
    }

    fun idiomas(): Set<Locale> {
        if (!esperar(8000)) return emptySet()
        val t = tts ?: return emptySet()
        return try { t.availableLanguages ?: emptySet() } catch (e: Exception) { emptySet() }
    }

    /** Voces del motor base para un idioma ("es", "es-ES"...). */
    fun vocesBase(idioma: String): List<Voice> {
        if (!esperar(8000)) return emptyList()
        val t = tts ?: return emptyList()
        val loc = Locale.forLanguageTag(idioma.ifEmpty { "es" })
        return try {
            (t.voices ?: emptySet<Voice>()).filter { it.locale.language == loc.language }
                .sortedWith(compareBy<Voice>({ it.isNetworkConnectionRequired }, { it.locale.toLanguageTag() }, { it.name }))
        } catch (e: Exception) { emptyList() }
    }

    private fun elegirVoz(t: TextToSpeech, loc: Locale, nombre: String): Boolean {
        return try {
            val todas: Set<Voice> = t.voices ?: emptySet()
            var v: Voice? = null
            if (nombre.isNotEmpty()) v = todas.firstOrNull { it.name == nombre && it.locale.language == loc.language }
            if (v == null) {
                v = todas.filter { it.locale.language == loc.language && !it.isNetworkConnectionRequired }
                    .sortedWith(compareBy<Voice>({ if (it.locale.country == loc.country) 0 else 1 }, { -it.quality }))
                    .firstOrNull()
            }
            if (v != null) t.setVoice(v) == TextToSpeech.SUCCESS
            else t.setLanguage(loc) >= TextToSpeech.LANG_AVAILABLE
        } catch (e: Exception) { false }
    }

    // ------------------------------------------------------------------ síntesis

    /**
     * Genera [texto] con el motor base y devuelve el audio en bruto (sin efectos), o null si falla o se cancela.
     * Bloquea hasta terminar: llamar siempre desde un hilo de trabajo, nunca desde el principal.
     */
    fun sintetizar(texto: String, loc: Locale, vozBase: String, velocidad: Float, tono: Float, cancelado: () -> Boolean): Pcm? {
        if (!esperar(15000)) return null
        val t = tts ?: return null
        val contexto = app ?: return null
        synchronized(candado) {
            if (!elegirVoz(t, loc, vozBase)) return null
            t.setSpeechRate(velocidad.coerceIn(0.25f, 4f))
            t.setPitch(tono.coerceIn(0.25f, 3f))
            contador++
            val id = "ov$contador"
            val latch = CountDownLatch(1)
            esperas[id] = latch
            val f = File(contexto.cacheDir, "base_$id.wav")
            val r = t.synthesizeToFile(texto, Bundle(), f, id)
            if (r != TextToSpeech.SUCCESS) { esperas.remove(id); f.delete(); return null }
            val limite = System.currentTimeMillis() + 90000L
            while (!latch.await(100, TimeUnit.MILLISECONDS)) {
                if (cancelado() || System.currentTimeMillis() > limite) {
                    try { t.stop() } catch (e: Exception) { }
                    esperas.remove(id); errores.remove(id); f.delete()
                    return null
                }
            }
            esperas.remove(id)
            val huboError = errores.remove(id)
            val bytes = if (f.exists()) f.readBytes() else null
            f.delete()
            if (huboError || bytes == null) return null
            return Wav.leer(bytes)
        }
    }
}
