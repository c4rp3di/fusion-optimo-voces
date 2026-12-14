package com.optimo.voces

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Graba del micrófono a 44,1 kHz mono sin procesar (sin cancelación de ruido ni control automático de ganancia, que
 * estropean un dataset). La bajada a 22,05 kHz y el recorte los hace AudioUtil al terminar.
 */
class Grabador {
    @Volatile var nivel = 0f
    @Volatile var pico = 0f
    @Volatile private var activo = false
    private var rec: AudioRecord? = null
    private var hilo: Thread? = null
    private val trozos = ArrayList<ShortArray>()

    /** Devuelve "" si empezó a grabar, o el motivo del fallo. Requiere el permiso RECORD_AUDIO ya concedido. */
    @SuppressLint("MissingPermission")
    fun iniciar(): String {
        val minimo = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimo <= 0) return "El micrófono no admite 44,1 kHz."
        val tam = max(minimo * 2, 8192)
        var r: AudioRecord? = null
        val fuentes = intArrayOf(MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (fuente in fuentes) {
            try {
                val c = AudioRecord(fuente, 44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, tam)
                if (c.state == AudioRecord.STATE_INITIALIZED) { r = c; break }
                c.release()
            } catch (e: Exception) { }
        }
        if (r == null) return "No se pudo abrir el micrófono (¿está concedido el permiso?)."
        val grabadora: AudioRecord = r
        rec = grabadora
        synchronized(trozos) { trozos.clear() }
        nivel = 0f
        pico = 0f
        activo = true
        grabadora.startRecording()
        val h = Thread {
            val buf = ShortArray(2048)
            while (activo) {
                val n = grabadora.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) continue
                var m = 0
                var s = 0.0
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    val a = abs(v)
                    if (a > m) m = a
                    s += v.toDouble() * v.toDouble()
                }
                nivel = (sqrt(s / n) / 32768.0).toFloat()
                val p = m / 32768f
                if (p > pico) pico = p
                synchronized(trozos) { trozos.add(buf.copyOf(n)) }
            }
        }
        hilo = h
        h.start()
        return ""
    }

    /** Para y devuelve todo lo grabado (44,1 kHz, mono, 16 bits). */
    fun parar(): ShortArray {
        activo = false
        try { hilo?.join(1000) } catch (e: InterruptedException) { }
        try { rec?.stop() } catch (e: Exception) { }
        try { rec?.release() } catch (e: Exception) { }
        rec = null
        hilo = null
        synchronized(trozos) {
            var total = 0
            for (t in trozos) total += t.size
            val out = ShortArray(total)
            var o = 0
            for (t in trozos) { System.arraycopy(t, 0, out, o, t.size); o += t.size }
            trozos.clear()
            return out
        }
    }
}
