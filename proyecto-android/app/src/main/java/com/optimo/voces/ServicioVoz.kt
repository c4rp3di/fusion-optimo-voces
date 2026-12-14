package com.optimo.voces

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import java.util.Locale

/** Códigos ISO de 3 letras (los que manda el sistema: "spa", "ESP") <-> Locale. */
object Idiomas {
    private val idioma3: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (l in Locale.getAvailableLocales()) { try { m[l.getISO3Language()] = l.language } catch (e: Exception) { } }
        m
    }
    private val pais3: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (l in Locale.getAvailableLocales()) { try { if (l.country.isNotEmpty()) m[l.getISO3Country()] = l.country } catch (e: Exception) { } }
        m
    }

    fun locale(idioma: String?, pais: String?, variante: String?): Locale {
        val i = idioma ?: ""
        val l = if (i.length == 3) (idioma3[i] ?: i) else i
        val pc = pais ?: ""
        val p = if (pc.length == 3) (pais3[pc] ?: "") else pc
        return Locale(l, p, variante ?: "")
    }
}

/**
 * Motor de texto a voz de Android. Aparece en Ajustes > Salida de texto a voz; cualquier app que lea en voz alta
 * (como el modo lectura de Optimo) puede usarlo. Genera el habla con el motor base y le aplica el perfil elegido.
 */
class ServicioVoz : TextToSpeechService() {

    @Volatile private var cancelar = false
    @Volatile private var perfilForzado: String? = null
    @Volatile private var idiomaActual: Locale = Locale("es", "ES")

    override fun onCreate() {
        super.onCreate()
        Almacen.iniciar(applicationContext)
        Motor.asegurar(applicationContext)
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        Motor.disponible(Idiomas.locale(lang, country, variant))

    override fun onGetLanguage(): Array<String> {
        val l = idiomaActual
        val i3 = try { l.getISO3Language() } catch (e: Exception) { "spa" }
        val p3 = try { l.getISO3Country() } catch (e: Exception) { "" }
        return arrayOf(i3, p3, l.variant)
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val loc = Idiomas.locale(lang, country, variant)
        val r = Motor.disponible(loc)
        if (r >= TextToSpeech.LANG_AVAILABLE) {
            idiomaActual = loc
            perfilForzado = null // la app eligió idioma, no una voz: se usa la voz activa del estudio
        }
        return r
    }

    // ------------------------------------------------------------------ voces (una por perfil e idioma)

    private fun nombreVoz(p: Perfil, loc: Locale): String = p.id + "@" + loc.toLanguageTag()

    override fun onGetVoices(): List<Voice> {
        val idiomas = Motor.idiomas().filter { it.language in OFRECIDOS }
        val out = ArrayList<Voice>()
        for (p in Almacen.perfiles()) {
            for (loc in idiomas) {
                out.add(Voice(nombreVoz(p, loc), loc, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet<String>()))
            }
        }
        return out
    }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val loc = Idiomas.locale(lang, country, variant)
        if (Motor.disponible(loc) < TextToSpeech.LANG_AVAILABLE) return null
        return nombreVoz(Almacen.activo(), loc)
    }

    override fun onIsValidVoiceName(voiceName: String?): Int {
        val id = voiceName?.substringBefore('@') ?: return TextToSpeech.ERROR
        return if (Almacen.perfil(id) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    }

    override fun onLoadVoice(voiceName: String?): Int {
        if (voiceName == null) return TextToSpeech.ERROR
        val id = voiceName.substringBefore('@')
        if (Almacen.perfil(id) == null) return TextToSpeech.ERROR
        val loc = Locale.forLanguageTag(voiceName.substringAfter('@', "es-ES"))
        perfilForzado = id
        idiomaActual = loc
        return TextToSpeech.SUCCESS
    }

    // ------------------------------------------------------------------ síntesis

    override fun onStop() {
        cancelar = true
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        cancelar = false
        val texto = (request.charSequenceText ?: "").toString()
        val loc = Idiomas.locale(request.language, request.country, request.variant)
        val perfil = Almacen.perfil(perfilForzado) ?: Almacen.activo()
        val velocidad = request.speechRate / 100f
        val tono = request.pitch / 100f

        var iniciado = false
        val hubo = Sintesis.generar(texto, loc, perfil, velocidad, tono, { cancelar }) { fm, muestras ->
            if (!iniciado) {
                callback.start(fm, AudioFormat.ENCODING_PCM_16BIT, 1)
                iniciado = true
            }
            val bytes = Wav.bytes16(muestras)
            val max = callback.maxBufferSize
            var o = 0
            var seguir = true
            while (o < bytes.size && seguir) {
                val n = Math.min(max, bytes.size - o)
                seguir = callback.audioAvailable(bytes, o, n) == TextToSpeech.SUCCESS
                o += n
            }
            seguir
        }
        if (cancelar) return
        if (!hubo) {
            callback.error()
        } else {
            if (!iniciado) callback.start(22050, AudioFormat.ENCODING_PCM_16BIT, 1) // texto vacío: silencio válido
            callback.done()
        }
    }

    companion object {
        private val OFRECIDOS = setOf("es", "en", "ca", "gl", "eu", "fr", "de", "it", "pt")
    }
}
