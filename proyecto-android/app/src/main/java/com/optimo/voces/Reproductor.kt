package com.optimo.voces

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/** Reproduce audio generado (la prueba de una voz, o una grabación del dataset). Una sola cosa suena a la vez. */
object Reproductor {
    @Volatile private var pista: AudioTrack? = null
    @Volatile private var detener = false

    fun reproducir(fm: Int, x: FloatArray, alTerminar: () -> Unit) {
        parar()
        val datos = Wav.aShort(x)
        detener = false
        Thread {
            var t: AudioTrack? = null
            try {
                val minimo = AudioTrack.getMinBufferSize(fm, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                t = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(fm)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(Math.max(minimo, 8192))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                pista = t
                t.play()
                var o = 0
                while (o < datos.size && !detener) {
                    val n = Math.min(4096, datos.size - o)
                    val w = t.write(datos, o, n)
                    if (w <= 0) break
                    o += w
                }
                // lo escrito aún tiene que sonar: como mucho lo que cabe en el búfer
                var espera = 0
                while (!detener && t.playbackHeadPosition < datos.size && espera < 200) {
                    Thread.sleep(25)
                    espera++
                }
            } catch (e: Exception) {
                // sin salida de audio: se termina en silencio
            } finally {
                try { t?.stop() } catch (e: Exception) { }
                try { t?.release() } catch (e: Exception) { }
                if (pista === t) pista = null
                alTerminar()
            }
        }.start()
    }

    fun parar() {
        detener = true
        try { pista?.pause(); pista?.flush() } catch (e: Exception) { }
    }
}
