package com.optimo.voces

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Un modelo de voz de Piper (.onnx + .onnx.json) ejecutado en el móvil con ONNX Runtime.
 * El texto se pasa a fonemas con [Fonemas] (los mismos con los que se entrenó) y de ahí a ids con el mapa del JSON.
 */
class Neuronal private constructor(
    private val env: OrtEnvironment,
    private val sesion: OrtSession,
    private val mapa: Map<String, IntArray>,
    val fm: Int,
    private val ruido: Float,
    private val ruidoW: Float,
    private val longitud: Float,
    private val hablantes: Int
) {
    /** Habla [texto]; [ritmo] 1 = normal, >1 más rápido. Devuelve null si falla (el motivo queda en [ultimoError]). */
    fun sintetizar(texto: String, ritmo: Float, cancelado: () -> Boolean, expresividad: Float = 0f, variacionRitmo: Float = 0f): Pcm? {
        val ids = Fonemas.ids(Fonemas.fonemizar(texto), mapa)
        if (ids.size < 4) return null
        if (cancelado()) return null
        val entradas = HashMap<String, OnnxTensor>()
        try {
            entradas["input"] = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1L, ids.size.toLong()))
            entradas["input_lengths"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(ids.size.toLong())), longArrayOf(1L))
            val escala = longitud / Math.max(0.3f, Math.min(3f, ritmo))
            entradas["scales"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(if (expresividad > 0.05f) expresividad else ruido, escala, if (variacionRitmo > 0.05f) variacionRitmo else ruidoW)), longArrayOf(3L))
            if (sesion.inputNames.contains("sid")) {
                entradas["sid"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0L)), longArrayOf(1L))
            }
            sesion.run(entradas).use { r ->
                val t = r.get(0) as OnnxTensor
                val fb = t.floatBuffer
                val a = FloatArray(fb.remaining())
                fb.get(a)
                var pico = 0f
                for (v in a) { val x = Math.abs(v); if (x > pico) pico = x }
                if (pico > 0.01f) {
                    val g = 0.85f / pico
                    for (i in a.indices) a[i] *= g
                }
                return Pcm(fm, a)
            }
        } catch (e: Exception) {
            ultimoError = "El modelo falló al hablar: " + (e.message ?: e.javaClass.simpleName)
            return null
        } finally {
            for (t in entradas.values) { try { t.close() } catch (e: Exception) { } }
        }
    }

    fun cerrar() {
        try { sesion.close() } catch (e: Exception) { }
    }

    companion object {
        @Volatile var ultimoError: String = ""
        private var actual: Neuronal? = null
        private var actualId = ""

        /** El modelo [id] cargado (se conserva el último usado). null si no existe o no carga; ver [ultimoError]. */
        @Synchronized
        fun obtener(id: String): Neuronal? {
            if (actual != null && actualId == id) return actual
            actual?.cerrar()
            actual = null
            actualId = ""
            ultimoError = ""
            try {
                val dir = File(Modelos.raiz(), id)
                val onnx = File(dir, "modelo.onnx")
                val json = File(dir, "modelo.onnx.json")
                if (!onnx.exists() || !json.exists()) {
                    ultimoError = "El modelo «$id» no está en el móvil (impórtalo de nuevo)."
                    return null
                }
                val j = JSONObject(json.readText(Charsets.UTF_8))
                val fm = j.getJSONObject("audio").optInt("sample_rate", 22050)
                val inf = j.optJSONObject("inference")
                val ruido = inf?.optDouble("noise_scale", 0.667) ?: 0.667
                val longitud = inf?.optDouble("length_scale", 1.0) ?: 1.0
                val ruidoW = inf?.optDouble("noise_w", 0.8) ?: 0.8
                val pim = j.getJSONObject("phoneme_id_map")
                val mapa = HashMap<String, IntArray>()
                for (k in pim.keys()) {
                    val arr = pim.getJSONArray(k)
                    mapa[k] = IntArray(arr.length()) { arr.getInt(it) }
                }
                val env = OrtEnvironment.getEnvironment()
                val opciones = OrtSession.SessionOptions()
                opciones.setIntraOpNumThreads(4)
                opciones.setMemoryPatternOptimization(false)   // en ClonaVoz daba errores de Reshape al repetir frases
                val sesion = env.createSession(onnx.absolutePath, opciones)
                val n = Neuronal(env, sesion, mapa, fm, ruido.toFloat(), ruidoW.toFloat(), longitud.toFloat(), j.optInt("num_speakers", 1))
                actual = n
                actualId = id
                return n
            } catch (e: Throwable) {
                ultimoError = "No se pudo cargar el modelo: " + (e.message ?: e.javaClass.simpleName)
                return null
            }
        }

        @Synchronized
        fun soltar() {
            actual?.cerrar()
            actual = null
            actualId = ""
        }
    }
}
