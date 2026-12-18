package com.optimo.voces

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Limpieza de la voz (1.3.0). Lógica pura, escrita desde cero:
 *  - [reducirRuido]: resta espectral con perfil de ruido tomado de los fragmentos más silenciosos.
 *  - [puerta]: puerta de ruido que atenúa los huecos entre palabras.
 *  - [suavizarSiseo]: reductor de sibilantes ("s" estridentes).
 *  - [igualar]: compresor suave + normalización de nivel, para que no haya frases más flojas que otras.
 */
object Limpieza {

    fun hay(p: Perfil) = p.limpiaRuido > 0.01f || p.puerta > 0.01f || p.siseo > 0.01f || p.igualar > 0.01f

    fun aplicar(x0: FloatArray, fm: Int, p: Perfil): FloatArray {
        var x = x0
        if (x.isEmpty()) return x
        if (p.limpiaRuido > 0.01f) x = reducirRuido(x, fm, p.limpiaRuido)
        if (p.puerta > 0.01f) x = puerta(x, fm, p.puerta)
        if (p.siseo > 0.01f) x = suavizarSiseo(x, fm, p.siseo)
        if (p.igualar > 0.01f) x = igualar(x, fm, p.igualar)
        return x
    }

    // ------------------------------------------------------------------ reducción de ruido (STFT)

    fun reducirRuido(x: FloatArray, fm: Int, a: Float): FloatArray {
        val k = a.coerceIn(0f, 1f)
        val n = 1024; val salto = n / 4; val bins = n / 2 + 1
        if (x.size < n) return x
        val win = DoubleArray(n) { 0.5 - 0.5 * cos(2.0 * PI * it / n) }
        val tramas = (x.size + n) / salto + 1
        val mag = Array(tramas) { DoubleArray(bins) }
        val fase = Array(tramas) { DoubleArray(bins) }
        val energia = DoubleArray(tramas)
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (t in 0 until tramas) {
            val pos = t * salto - n / 2 + salto   // centrado
            var e = 0.0
            for (j in 0 until n) {
                val i = pos + j
                re[j] = if (i in x.indices) x[i] * win[j] else 0.0
                im[j] = 0.0
                e += re[j] * re[j]
            }
            energia[t] = e
            EfectosExtra.fft(re, im, false)
            for (b in 0 until bins) { mag[t][b] = sqrt(re[b] * re[b] + im[b] * im[b]); fase[t][b] = Math.atan2(im[b], re[b]) }
        }
        // perfil de ruido: media de las tramas con menos energía (el 12 %, mínimo 4) que no sean silencio digital
        val orden = energia.indices.sortedBy { energia[it] }
        val nRuido = max(4, tramas / 8).coerceAtMost(tramas)
        val ruido = DoubleArray(bins)
        for (q in 0 until nRuido) for (b in 0 until bins) ruido[b] += mag[orden[q]][b] / nRuido
        // suavizado en frecuencia del perfil
        val rs = DoubleArray(bins) { b -> var s = 0.0; var c = 0; for (d in -3..3) { val bb = b + d; if (bb in 0 until bins) { s += ruido[bb]; c++ } }; s / c }
        val alfa = 1.0 + 2.5 * k          // sobresustracción
        val suelo = 0.30 * (1.0 - 0.8 * k)  // ganancia mínima (de -10 dB a -25 dB)
        // ganancias con suavizado temporal (evita el "ruido musical")
        val gPrev = DoubleArray(bins) { 1.0 }
        val salida = FloatArray(x.size)
        val norma = FloatArray(x.size)
        for (t in 0 until tramas) {
            for (b in 0 until bins) {
                val m = mag[t][b]
                var g = if (m > 1e-12) 1.0 - alfa * rs[b] / m else suelo
                g = max(suelo, min(1.0, g))
                // sube rápido, baja despacio
                g = if (g > gPrev[b]) g else 0.6 * gPrev[b] + 0.4 * g
                gPrev[b] = g
                val mm = m * g
                re[b] = mm * cos(fase[t][b]); im[b] = mm * Math.sin(fase[t][b])
            }
            for (b in 1 until n / 2) { re[n - b] = re[b]; im[n - b] = -im[b] }
            im[0] = 0.0; im[n / 2] = 0.0
            EfectosExtra.fft(re, im, true)
            val pos = t * salto - n / 2 + salto
            for (j in 0 until n) {
                val i = pos + j
                if (i in x.indices) { salida[i] += (re[j] * win[j]).toFloat(); norma[i] += (win[j] * win[j]).toFloat() }
            }
        }
        for (i in salida.indices) salida[i] = if (norma[i] > 1e-6f) salida[i] / norma[i] else x[i]
        return salida
    }

    // ------------------------------------------------------------------ puerta de ruido

    fun puerta(x: FloatArray, fm: Int, a: Float): FloatArray {
        val k = a.coerceIn(0f, 1f)
        val vent = max(8, (0.010 * fm).toInt())
        // nivel de referencia = RMS de las tramas de 10 ms más fuertes (percentil 95): no depende de un pico suelto
        val nT = x.size / vent
        if (nT < 4) return x
        val niv = DoubleArray(nT) { t -> var q = 0.0; for (i in t * vent until (t + 1) * vent) q += x[i].toDouble() * x[i]; sqrt(q / vent) }
        val ref = niv.sortedArray()[(nT * 0.95).toInt().coerceAtMost(nT - 1)]
        if (ref < 1e-5) return x
        val umbral = ref * 10.0.pow((-55.0 + 30.0 * k) / 20.0)   // de -55 dB a -25 dB bajo la voz fuerte
        val cierre = umbral * 0.7
        val cAt = 1.0 - exp(-1.0 / (0.004 * fm))
        val cRe = 1.0 - exp(-1.0 / (0.090 * fm))
        val retencion = (0.040 * fm).toInt()
        val minimo = 0.04 + 0.08 * (1.0 - k)                       // hasta -28 dB de atenuación
        // envolvente RMS por ventana móvil
        val cuad = DoubleArray(x.size + 1)
        for (i in x.indices) cuad[i + 1] = cuad[i] + x[i].toDouble() * x[i]
        val y = FloatArray(x.size)
        var abierta = false; var resto = 0; var g = minimo
        for (i in x.indices) {
            val ini = max(0, i - vent / 2); val fin = min(x.size, i + vent / 2)
            val env = sqrt((cuad[fin] - cuad[ini]) / max(1, fin - ini))
            if (env > umbral) { abierta = true; resto = retencion }
            else if (abierta && env < cierre) { if (resto > 0) resto-- else abierta = false }
            val obj = if (abierta) 1.0 else minimo
            g += (obj - g) * (if (obj > g) cAt else cRe)
            y[i] = (x[i] * g).toFloat()
        }
        return y
    }

    // ------------------------------------------------------------------ reductor de sibilantes

    fun suavizarSiseo(x: FloatArray, fm: Int, a: Float): FloatArray {
        val k = a.coerceIn(0f, 1f)
        val f0 = min(5000.0, 0.22 * fm); val f1 = 0.45 * fm
        if (f1 <= f0 + 500) return x
        val banda = EfectosExtra.pasoBajo(EfectosExtra.pasoAlto(x, fm, f0), fm, f1)
        val cAt = 1.0 - exp(-1.0 / (0.002 * fm))
        val cRe = 1.0 - exp(-1.0 / (0.030 * fm))
        val umbral = 0.55 - 0.30 * k                  // proporción de la banda respecto al total
        val maxRed = 0.40 - 0.30 * k                  // ganancia mínima de la banda (de -8 dB a -20 dB, según k)
        var eb = 0.0; var et = 0.0; var g = 1.0
        val y = FloatArray(x.size)
        for (i in x.indices) {
            val b = abs(banda[i]).toDouble(); val t = abs(x[i]).toDouble()
            eb += (b - eb) * (if (b > eb) cAt else cRe)
            et += (t - et) * (if (t > et) cAt else cRe)
            val prop = if (et > 1e-4) eb / et else 0.0
            val obj = if (prop > umbral) max(maxRed, (umbral / prop).pow(2.0)) else 1.0
            g += (obj - g) * (if (obj < g) cAt else cRe)
            y[i] = (x[i] - (1.0 - g) * banda[i]).toFloat()
        }
        return y
    }

    // ------------------------------------------------------------------ igualar volumen

    fun igualar(x: FloatArray, fm: Int, a: Float): FloatArray {
        val k = a.coerceIn(0f, 1f)
        val c = EfectosExtra.comprimir(x, fm, 0.25f - 0.12f * k, 1.5f + 3f * k, 8f, 120f, 1f)
        // normaliza el nivel RMS de las zonas con voz a ~ -20 dBFS (sin pasar del límite de pico)
        var s = 0.0; var m = 0; var pico = 0f
        for (v in c) { pico = max(pico, abs(v)); if (abs(v) > 0.01f) { s += v.toDouble() * v; m++ } }
        if (m < 100 || pico < 1e-4f) return c
        val rms = sqrt(s / m)
        val g = (0.10 / rms).coerceIn(0.5, 4.0)
        val total = (1.0 + (g - 1.0) * k).toFloat()
        val tope = 0.95f / pico
        val gf = min(total, max(tope, 1f))
        return FloatArray(c.size) { (c[it] * gf) }
    }
}
