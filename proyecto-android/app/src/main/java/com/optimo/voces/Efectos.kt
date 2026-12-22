package com.optimo.voces

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Cadena de efectos sobre audio mono en coma flotante. Lógica pura (sin Android).
 * Orden: tamaño de garganta -> afinación -> filtros -> bits -> robot -> distorsión -> coro -> efecto de carácter -> eco -> reverb ->
 * entorno -> ecualizador -> volumen y limitador.
 */
object Efectos {

    /** [cuerpo] = muestras que corresponden al texto; el resto de [audio] es la cola de eco/reverb. */
    class Resultado(val audio: FloatArray, val cuerpo: Int)

    /** Factor de remuestreo del "tamaño de garganta" (1 = sin cambio). Sube tono y timbre a la vez. */
    fun razon(p: Perfil): Double = 2.0.pow(p.tamano / 12.0)

    fun procesar(entrada: FloatArray, fm: Int, p: Perfil): Resultado {
        var x = entrada.copyOf()
        if (Limpieza.hay(p)) x = Limpieza.aplicar(x, fm, p)
        if (abs(p.tamano) > 0.01f) x = remuestrear(x, fm, razon(p))
        if (abs(p.afinacion) > 0.05f) x = EfectosExtra.cambiarTono(x, fm, p.afinacion)
        if (p.efecto == "cantar" && p.efectoInt > 0.01f)       // el modo canto alarga las vocales: se hace antes de medir el cuerpo
            x = Canto.cantar(x, fm, Canto.cancion(p.cantoPartitura, p.cantoBpm, p.cantoCorreccionMs, p.cantoVibrato, p.cantoVibratoHz,
                p.cantoVibratoRetrasoMs, p.cantoTranspon, p.cantoRepetir, p.cantoRitmo, p.cantoSilabas, p.efectoInt, p.cantoHumanizar))
        val cuerpo = x.size

        if (p.pasoAlto > 20f) {
            val f = min(p.pasoAlto.toDouble(), 0.45 * fm)
            x = biquad(x, fm, f, true); x = biquad(x, fm, f, true)
        }
        if (p.pasoBajo > 100f) {
            val f = min(p.pasoBajo.toDouble(), 0.45 * fm)
            x = biquad(x, fm, f, false); x = biquad(x, fm, f, false)
        }
        if (p.bits < 16 || p.reduccion > 1) x = aplastar(x, p.bits, p.reduccion)
        if (p.robot > 0.01f) x = robot(x, fm, p.robotHz, p.robot)
        if (p.distorsion > 0.01f) x = distorsion(x, p.distorsion)
        if (p.coro > 0.01f) x = coro(x, fm, p.coro)
        if (p.efecto.isNotEmpty() && p.efecto != "cantar" && p.efectoInt > 0.01f) x = EfectosExtra.efecto(x, fm, p.efecto, p.efectoInt, Canto.opciones(p.cantoEscala, p.cantoMelodia, p.cantoAplanar, p.cantoTranspon, p.cantoNotaMs, p.cantoHumanizar))
        if (p.ecoMezcla > 0.01f && p.ecoRep > 0.01f) x = eco(x, fm, p.ecoMs, p.ecoRep, p.ecoMezcla)
        if (p.reverbMezcla > 0.01f) x = reverb(x, fm, p.reverbSala, p.reverbAmort, p.reverbMezcla)
        if (p.entorno.isNotEmpty() && p.entornoInt > 0.01f) x = EfectosExtra.entorno(x, fm, p.entorno, p.entornoInt)
        if (p.ecualizador.isNotEmpty()) x = EfectosExtra.ecualizar(x, fm, p.ecualizador)

        val v = p.volumen
        for (i in x.indices) x[i] = limitar(x[i] * v)
        return Resultado(x, min(cuerpo, x.size))
    }

    /** Limitador suave: transparente por debajo de 0,9 y nunca pasa de 1. */
    fun limitar(v: Float): Float {
        val a = abs(v)
        if (a <= 0.9f) return v
        val s = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
        return if (v < 0f) -s else s
    }

    // ---------------------------------------------------------------- remuestreo (tamaño de garganta)

    fun remuestrear(x: FloatArray, fm: Int, r: Double): FloatArray {
        if (x.isEmpty() || abs(r - 1.0) < 1e-6) return x
        var src = x
        if (r > 1.0) { // al acelerar hay que quitar antes lo que quedaría por encima de Nyquist
            val fc = 0.45 * fm / r
            src = biquad(biquad(x, fm, fc, false), fm, fc, false)
        }
        val n = max(1, (src.size / r).toInt())
        val out = FloatArray(n)
        val ult = src.size - 1
        for (i in 0 until n) {
            val t = i * r
            val k = floor(t).toInt()
            val f = (t - k).toFloat()
            val p0 = src[max(0, min(ult, k - 1))]
            val p1 = src[max(0, min(ult, k))]
            val p2 = src[max(0, min(ult, k + 1))]
            val p3 = src[max(0, min(ult, k + 2))]
            out[i] = 0.5f * ((2f * p1) + (-p0 + p2) * f + (2f * p0 - 5f * p1 + 4f * p2 - p3) * f * f +
                (-p0 + 3f * p1 - 3f * p2 + p3) * f * f * f)
        }
        return out
    }

    // ---------------------------------------------------------------- filtros

    /** Filtro de 2.º orden (RBJ, Q = 0,707). [alto] = paso alto; si no, paso bajo. */
    fun biquad(x: FloatArray, fm: Int, fc: Double, alto: Boolean): FloatArray {
        val w0 = 2.0 * PI * fc / fm
        val c = cos(w0)
        val alfa = sin(w0) / (2.0 * 0.7071)
        val b0: Double; val b1: Double; val b2: Double
        if (alto) { b0 = (1 + c) / 2; b1 = -(1 + c); b2 = (1 + c) / 2 } else { b0 = (1 - c) / 2; b1 = 1 - c; b2 = (1 - c) / 2 }
        val a0 = 1 + alfa
        val a1 = -2 * c
        val a2 = 1 - alfa
        val nb0 = b0 / a0; val nb1 = b1 / a0; val nb2 = b2 / a0; val na1 = a1 / a0; val na2 = a2 / a0
        val y = FloatArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val xi = x[i].toDouble()
            val yi = nb0 * xi + nb1 * x1 + nb2 * x2 - na1 * y1 - na2 * y2
            x2 = x1; x1 = xi; y2 = y1; y1 = yi
            y[i] = yi.toFloat()
        }
        return y
    }

    // ---------------------------------------------------------------- carácter

    fun aplastar(x: FloatArray, bits: Int, reduccion: Int): FloatArray {
        val niveles = (1 shl (max(2, min(16, bits)) - 1)).toFloat()
        val k = max(1, reduccion)
        val y = FloatArray(x.size)
        var mantener = 0f
        for (i in x.indices) {
            if (i % k == 0) mantener = (x[i] * niveles).roundToInt() / niveles
            y[i] = mantener
        }
        return y
    }

    fun robot(x: FloatArray, fm: Int, hz: Float, mezcla: Float): FloatArray {
        val y = FloatArray(x.size)
        val paso = 2.0 * PI * hz / fm
        for (i in x.indices) {
            val m = sin(paso * i).toFloat()
            y[i] = x[i] * ((1f - mezcla) + mezcla * m)
        }
        return y
    }

    fun distorsion(x: FloatArray, cantidad: Float): FloatArray {
        val g = 1.0 + 30.0 * cantidad
        val norma = tanh(g)
        val y = FloatArray(x.size)
        for (i in x.indices) y[i] = (tanh(g * x[i]) / norma).toFloat()
        return y
    }

    fun coro(x: FloatArray, fm: Int, mezcla: Float): FloatArray {
        val base = 0.022 * fm
        val prof = 0.006 * fm
        val y = FloatArray(x.size)
        for (i in x.indices) {
            var suma = 0f
            for (v in 0 until 2) {
                val lfo = sin(2.0 * PI * (if (v == 0) 0.7 else 1.1) * i / fm + v * 1.7)
                val retardo = base + prof * lfo
                val t = i - retardo
                if (t >= 0.0) {
                    val k = floor(t).toInt()
                    val f = (t - k).toFloat()
                    val a = x[k]
                    val b = if (k + 1 < x.size) x[k + 1] else 0f
                    suma += a + (b - a) * f
                }
            }
            y[i] = x[i] + mezcla * 0.5f * suma
        }
        return y
    }

    // ---------------------------------------------------------------- eco

    /** Eco con realimentación. Alarga la señal para que quepan las repeticiones (hasta 4 s). */
    fun eco(x: FloatArray, fm: Int, ms: Int, rep: Float, mezcla: Float): FloatArray {
        val d = max(1, ms * fm / 1000)
        val fb = min(0.9f, max(0f, rep))
        val veces = min(12, ceil(ln(0.02) / ln(fb.toDouble())).toInt())
        val extra = min(d * veces, 4 * fm)
        val n = x.size + extra
        val e = FloatArray(n)
        val y = FloatArray(n)
        for (i in 0 until n) {
            val entra = if (i - d >= 0 && i - d < x.size) x[i - d] else 0f
            e[i] = entra + (if (i - d >= 0) fb * e[i - d] else 0f)
            y[i] = (if (i < x.size) x[i] else 0f) + mezcla * e[i]
        }
        return y
    }

    // ---------------------------------------------------------------- reverb (Freeverb)

    private val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val ALLPASS = intArrayOf(556, 441, 341, 225)

    /** Ganancia de la parte húmeda, calibrada para que a mezcla 1 suene a un nivel parecido al seco. */
    const val GANANCIA_REVERB = 2.4f

    fun reverb(x: FloatArray, fm: Int, sala: Float, amort: Float, mezcla: Float): FloatArray {
        val escala = fm / 44100.0
        val realim = (0.7 + 0.28 * sala.coerceIn(0f, 1f)).toFloat()
        val amortig = (0.4 * amort.coerceIn(0f, 1f)).toFloat()
        val cola = ((0.3 + 2.7 * sala.coerceIn(0f, 1f)) * fm).toInt()
        val n = x.size + cola

        val cb = Array(COMBS.size) { FloatArray(max(1, (COMBS[it] * escala).toInt())) }
        val ci = IntArray(COMBS.size)
        val cf = FloatArray(COMBS.size)
        val ab = Array(ALLPASS.size) { FloatArray(max(1, (ALLPASS[it] * escala).toInt())) }
        val ai = IntArray(ALLPASS.size)

        val y = FloatArray(n)
        for (i in 0 until n) {
            val ent = (if (i < x.size) x[i] else 0f) * 0.015f
            var suma = 0f
            for (c in cb.indices) {
                val buf = cb[c]
                val salida = buf[ci[c]]
                cf[c] = salida * (1f - amortig) + cf[c] * amortig
                buf[ci[c]] = ent + cf[c] * realim
                ci[c] = (ci[c] + 1) % buf.size
                suma += salida
            }
            var s = suma
            for (a in ab.indices) {
                val buf = ab[a]
                val prev = buf[ai[a]]
                val sal = -s + prev
                buf[ai[a]] = s + prev * 0.5f
                ai[a] = (ai[a] + 1) % buf.size
                s = sal
            }
            y[i] = (if (i < x.size) x[i] else 0f) + mezcla * GANANCIA_REVERB * s
        }
        return y
    }

    // ---------------------------------------------------------------- encadenado de trozos

    /**
     * Une trozos consecutivos dejando que la cola de eco/reverb de uno suene debajo del siguiente
     * (así entre frases no hay cortes ni silencios artificiales).
     */
    class Encadenador {
        private var acarreo = FloatArray(0)

        /** Añade un trozo y devuelve las muestras que ya se pueden reproducir. */
        fun agregar(r: Resultado): FloatArray {
            val n = max(r.audio.size, acarreo.size)
            val m = FloatArray(n)
            for (i in r.audio.indices) m[i] = r.audio[i]
            for (i in acarreo.indices) m[i] += acarreo[i]
            val emitir = min(r.cuerpo, n)
            acarreo = m.copyOfRange(emitir, n)
            return m.copyOfRange(0, emitir)
        }

        /** Al terminar: lo que queda (la cola), sin el silencio final. */
        fun resto(): FloatArray {
            var fin = acarreo.size
            while (fin > 0 && abs(acarreo[fin - 1]) < 0.0005f) fin--
            val salida = acarreo.copyOfRange(0, fin)
            val fundido = min(salida.size, 1500)
            for (i in 0 until fundido) salida[salida.size - 1 - i] *= i / fundido.toFloat()
            acarreo = FloatArray(0)
            return salida
        }
    }
}
