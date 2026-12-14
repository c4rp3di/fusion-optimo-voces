package com.optimo.voces

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Utilidades de audio para preparar las grabaciones del dataset y trocear texto. Lógica pura (sin Android). */
object AudioUtil {

    class Preparada(val muestras: ShortArray, val segundos: Float, val pico: Float, val aviso: String, val guardable: Boolean)

    private val FIR: FloatArray by lazy {
        // Paso bajo de 63 coeficientes (ventana de Hamming), corte en 0,22 de la frecuencia original: deja pasar hasta ~9,7 kHz a 44,1 kHz
        val n = 63
        val fc = 0.22
        val h = FloatArray(n)
        var suma = 0.0
        for (i in 0 until n) {
            val m = i - (n - 1) / 2.0
            val sinc = if (abs(m) < 1e-9) 2 * fc else sin(2 * PI * fc * m) / (PI * m)
            val ventana = 0.54 - 0.46 * kotlin.math.cos(2 * PI * i / (n - 1))
            val v = sinc * ventana
            h[i] = v.toFloat()
            suma += v
        }
        for (i in 0 until n) h[i] = (h[i] / suma).toFloat()
        h
    }

    /** Baja de 44100 a 22050 Hz (u otra frecuencia doble): filtro y toma una de cada dos muestras. */
    fun decimarPor2(x: FloatArray): FloatArray {
        val h = FIR
        val mitad = (h.size - 1) / 2
        val n = x.size / 2
        val y = FloatArray(n)
        for (k in 0 until n) {
            val c = 2 * k
            var s = 0f
            for (j in h.indices) {
                val idx = c + j - mitad
                if (idx >= 0 && idx < x.size) s += h[j] * x[idx]
            }
            y[k] = s
        }
        return y
    }

    fun pico(x: FloatArray): Float {
        var p = 0f
        for (v in x) { val a = abs(v); if (a > p) p = a }
        return p
    }

    /** Recorta el silencio del principio y del final, dejando [margenMs] a cada lado. */
    fun recortarSilencio(x: FloatArray, fm: Int, margenMs: Int = 200): FloatArray {
        val marco = max(1, fm / 100) // 10 ms
        val marcos = x.size / marco
        if (marcos < 3) return x
        val rms = FloatArray(marcos)
        var mayor = 0f
        for (m in 0 until marcos) {
            var s = 0.0
            for (i in 0 until marco) { val v = x[m * marco + i]; s += (v * v).toDouble() }
            rms[m] = sqrt(s / marco).toFloat()
            if (rms[m] > mayor) mayor = rms[m]
        }
        val umbral = max(mayor * 0.05f, 0.003f)
        var ini = 0
        while (ini < marcos && rms[ini] < umbral) ini++
        var fin = marcos - 1
        while (fin > ini && rms[fin] < umbral) fin--
        if (ini >= marcos) return x // todo silencio: no se toca
        val margen = fm * margenMs / 1000
        val desde = max(0, ini * marco - margen)
        val hasta = min(x.size, (fin + 1) * marco + margen)
        return x.copyOfRange(desde, hasta)
    }

    /**
     * Prepara una grabación cruda a 44,1 kHz para el dataset: baja a 22,05 kHz, recorta silencios y sube el nivel
     * si quedó bajo. No toca el audio si estaba saturado (el aviso pide repetir).
     */
    fun prepararGrabacion(crudo: ShortArray, fmEntrada: Int = 44100): Preparada {
        val f = FloatArray(crudo.size) { crudo[it] / 32768f }
        val bajado = if (fmEntrada == 44100) decimarPor2(f) else f
        val fm = if (fmEntrada == 44100) 22050 else fmEntrada
        val rec = recortarSilencio(bajado, fm)
        var p = pico(rec)
        var aviso = ""
        val guardable = p in 0.02f..0.98f
        if (p > 0.98f) aviso = "Saturada: baja el volumen o aléjate del micro y repite."
        else if (p < 0.02f) aviso = "Casi no se oye nada: acércate al micro y repite."
        else if (p < 0.9f) {
            val g = 0.9f / p
            for (i in rec.indices) rec[i] *= g
            p = 0.9f
        }
        if (rec.size < fm / 2 && aviso.isEmpty()) aviso = "Muy corta: ¿se cortó la frase?"
        return Preparada(Wav.aShort(rec), rec.size / fm.toFloat(), p, aviso, guardable)
    }

    /**
     * Divide un texto largo en trozos de hasta [max] caracteres, cortando por final de frase (. ! ? ; : salto de línea),
     * luego por comas y, si hace falta, por espacios. Así el primer audio sale antes y ningún trozo pasa el límite del motor.
     */
    fun trocear(texto: String, max: Int = 350): List<String> {
        val limpio = texto.replace(' ', ' ').trim()
        if (limpio.isEmpty()) return emptyList()
        val frases = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in limpio) {
            sb.append(ch)
            if (ch == '.' || ch == '!' || ch == '?' || ch == '…' || ch == ';' || ch == ':' || ch == '\n') {
                frases.add(sb.toString()); sb.setLength(0)
            }
        }
        if (sb.isNotBlank()) frases.add(sb.toString())

        val piezas = ArrayList<String>()
        for (f in frases) {
            var resto = f.trim()
            while (resto.length > max) {
                var corte = resto.lastIndexOf(',', max - 1)
                if (corte < max / 3) corte = resto.lastIndexOf(' ', max - 1)
                if (corte < max / 3) corte = max - 1
                piezas.add(resto.substring(0, corte + 1).trim())
                resto = resto.substring(corte + 1).trim()
            }
            if (resto.isNotEmpty()) piezas.add(resto)
        }
        // une piezas cortas para no hacer demasiadas llamadas al motor base
        val out = ArrayList<String>()
        val acum = StringBuilder()
        for (p in piezas) {
            if (acum.isNotEmpty() && acum.length + 1 + p.length > max) { out.add(acum.toString()); acum.setLength(0) }
            if (acum.isNotEmpty()) acum.append(' ')
            acum.append(p)
        }
        if (acum.isNotEmpty()) out.add(acum.toString())
        // un trozo sin ninguna letra ni cifra (p. ej. "...") no se manda al motor
        return out.filter { t -> t.any { it.isLetterOrDigit() } }
    }
}
