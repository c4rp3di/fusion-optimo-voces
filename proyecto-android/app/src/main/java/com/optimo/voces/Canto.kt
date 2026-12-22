package com.optimo.voces

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Efectos «cantarines» (1.5.0), lógica pura escrita desde cero:
 *  - [afinar] con modo 0 (autotune): lleva el tono de la voz a las notas de una escala.
 *  - [afinar] con modo 1 (melodía): la voz «canta» una melodía que se repite (cambia de nota en cada sílaba).
 *  - [susurro]: conserva el timbre pero sustituye la voz por soplo (fases aleatorias).
 * El cambio de tono es PSOLA en el dominio del tiempo: no cambia la duración ni la velocidad.
 */
object Canto {

    private const val HOP_MS = 10

    /** Tono fundamental (Hz) cada 10 ms; 0 = sin voz. */
    fun contorno(x: FloatArray, fm: Int): FloatArray {
        val d = max(1, fm / 8000)                       // se analiza a ~8 kHz: más rápido y suficiente
        val fd = fm / d
        val xd = FloatArray(x.size / d) { i -> var s = 0f; for (j in 0 until d) s += x[i * d + j]; s / d }
        val hop = fd * HOP_MS / 1000
        val nT = x.size / (fm * HOP_MS / 1000)
        val f0 = FloatArray(nT)
        if (xd.size < 400 || nT == 0) return f0
        val ventana = (0.040 * fd).toInt()
        val minLag = fd / 400; val maxLag = fd / 70
        var rmsG = 0.0; for (v in xd) rmsG += v.toDouble() * v; rmsG = sqrt(rmsG / xd.size)
        val r = DoubleArray(maxLag + 2)
        for (t in 0 until nT) {
            val centro = t * hop + hop / 2
            val ini = max(0, centro - ventana / 2)
            val fin = min(xd.size - maxLag - 1, ini + ventana)
            if (fin - ini < ventana / 2) continue
            var e0 = 0.0
            for (i in ini until fin) e0 += xd[i].toDouble() * xd[i]
            if (sqrt(e0 / (fin - ini)) < 0.12 * rmsG) continue
            var mejor = 0.0
            for (l in minLag..maxLag) {
                var s = 0.0; var e1 = 0.0
                for (i in ini until fin) { s += xd[i].toDouble() * xd[i + l]; e1 += xd[i + l].toDouble() * xd[i + l] }
                r[l] = s / sqrt(e0 * e1 + 1e-12)
                if (r[l] > mejor) mejor = r[l]
            }
            if (mejor < 0.55) continue
            // el lag más corto que sea máximo local y casi tan bueno como el mejor (evita dobles de octava)
            var lag = -1
            for (l in minLag + 1 until maxLag) if (r[l] >= 0.9 * mejor && r[l] >= r[l - 1] && r[l] >= r[l + 1]) { lag = l; break }
            if (lag < 0) continue
            // interpolación parabólica
            val a = r[lag - 1]; val b = r[lag]; val c = r[lag + 1]
            val den = a - 2 * b + c
            val delta = if (abs(den) > 1e-9) 0.5 * (a - c) / den else 0.0
            f0[t] = (fd / (lag + delta)).toFloat()
        }
        // mediana de 5 tramas (solo entre tramas con voz); quita saltos de octava sueltos
        val s = f0.copyOf()
        for (t in 2 until nT - 2) {
            if (f0[t] == 0f) continue
            val v = (t - 2..t + 2).map { f0[it] }.filter { it > 0f }.sorted()
            s[t] = v[v.size / 2]
        }
        return s
    }

    private fun aMidi(f: Float) = 69.0 + 12.0 * ln(f / 440.0) / ln(2.0)
    private fun aHz(m: Double) = (440.0 * 2.0.pow((m - 69.0) / 12.0)).toFloat()

    class Item(val id: String, val nombre: String, val notas: IntArray)

    /** Escalas (semitonos sobre la nota base) a las que se ajusta el autotune. */
    val ESCALAS = listOf(
        Item("mayor", "Mayor (alegre)", intArrayOf(0, 2, 4, 5, 7, 9, 11)),
        Item("menor", "Menor (triste)", intArrayOf(0, 2, 3, 5, 7, 8, 10)),
        Item("pentamayor", "Pentatónica mayor (popular)", intArrayOf(0, 2, 4, 7, 9)),
        Item("pentamenor", "Pentatónica menor (rock)", intArrayOf(0, 3, 5, 7, 10)),
        Item("blues", "Blues", intArrayOf(0, 3, 5, 6, 7, 10)),
        Item("cromatica", "Cromática (todas las notas)", intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11))
    )

    /** Melodías que «canta» el efecto Melodía cantarina (semitonos sobre la nota base). */
    val MELODIAS = listOf(
        Item("arpegio", "Arpegio (sube y baja)", intArrayOf(0, 4, 7, 12, 7, 4, 9, 5, 2, 7, 4, 0)),
        Item("escala", "Escala (sube y baja)", intArrayOf(0, 2, 4, 5, 7, 9, 11, 12, 11, 9, 7, 5, 4, 2)),
        Item("nana", "Nana (suave)", intArrayOf(0, 0, 7, 7, 9, 9, 7, 5, 5, 4, 4, 2, 2, 0)),
        Item("saltos", "Saltos (loca)", intArrayOf(0, 12, 7, -5, 4, 16, -3, 9, 0, 14, 5, -7)),
        Item("sirena", "Sirena (dos notas)", intArrayOf(0, 5, 0, 5, 0, 5, 7, 5))
    )

    fun escalaValida(id: String) = ESCALAS.any { it.id == id }
    fun melodiaValida(id: String) = MELODIAS.any { it.id == id }

    /** Ajustes del canto. Por defecto, los de un perfil nuevo. */
    class Opciones(
        val escala: IntArray = ESCALAS[0].notas,
        val melodia: IntArray = MELODIAS[0].notas,
        val aplanar: Float = 0.6f,      // 0 = conserva la entonación; 1 = monótona sobre la nota
        val transpon: Float = 0f,       // semitonos
        val notaFrames: Int = 20        // tramas de 10 ms por nota
    )

    fun opciones(escala: String, melodia: String, aplanar: Float, transpon: Float, notaMs: Float) = Opciones(
        (ESCALAS.firstOrNull { it.id == escala } ?: ESCALAS[0]).notas,
        (MELODIAS.firstOrNull { it.id == melodia } ?: MELODIAS[0]).notas,
        aplanar.coerceIn(0f, 1f), transpon.coerceIn(-12f, 12f), max(4, (notaMs / HOP_MS).roundToInt())
    )

    /** Tono objetivo por trama (0 = no tocar). [modo] 0 = autotune a escala mayor, 1 = melodía. [a] = fuerza 0..1. */
    fun objetivos(f0: FloatArray, modo: Int, a: Float, op: Opciones = Opciones()): FloatArray {
        val voz = f0.filter { it > 0f }.map { aMidi(it) }.sorted()
        val out = FloatArray(f0.size)
        if (voz.size < 5) return out
        val tonica = voz[voz.size / 2].roundToInt()
        var idx = -1; var contador = 0; var previa = false
        for (t in f0.indices) {
            val f = f0[t]
            if (f <= 0f) { previa = false; continue }
            val m = aMidi(f)
            val destino: Double
            if (modo == 0) {
                val rel = (m - tonica) * (1.0 - op.aplanar)        // «aplanar» comprime la entonación hacia la nota base
                val oct = floor(rel / 12.0)
                val r = rel - 12 * oct
                var mejor = 0.0; var dMin = 99.0
                for (n in op.escala.toList() + 12) { val d = abs(r - n); if (d < dMin) { dMin = d; mejor = n.toDouble() } }
                destino = tonica + 12 * oct + mejor + op.transpon
            } else {
                if (!previa) { idx++; contador = 0 } else { contador++; if (contador % op.notaFrames == 0) idx++ }
                destino = tonica + op.melodia[idx.coerceAtLeast(0) % op.melodia.size] + op.transpon + (1.0 - op.aplanar) * (m - tonica)
            }
            previa = true
            val fin = m + a * (destino - m)
            out[t] = aHz(fin)
        }
        return out
    }

    /** Marcas de análisis PSOLA: una por periodo en las zonas con voz (siguen los picos), cada 10 ms en el resto. */
    fun marcasAnalisis(x: FloatArray, fm: Int, f0: FloatArray): ArrayList<Int> {
        val hop = fm * HOP_MS / 1000
        val nT = f0.size
        fun idx(pos: Int) = min(nT - 1, max(0, pos / hop))
        fun periodo(pos: Int): Int { val f = f0[idx(pos)]; return if (f > 0f) (fm / f).roundToInt() else hop }
        val marcas = ArrayList<Int>()
        var pos = 0
        while (pos < x.size) {
            marcas.add(pos)
            val t = periodo(pos)
            var sig = pos + t
            if (f0[idx(pos)] > 0f && sig < x.size) {
                val lo = max(pos + t / 2, sig - t / 4); val hi = min(x.size - 1, sig + t / 4)
                var mejor = sig; var vm = -1e9f
                for (i in lo..hi) if (x[i] > vm) { vm = x[i]; mejor = i }
                sig = mejor
            }
            pos = max(pos + 1, sig)
        }
        return marcas
    }

    /** PSOLA: cambia el tono trama a trama sin tocar la duración. */
    fun psola(x: FloatArray, fm: Int, f0: FloatArray, obj: FloatArray): FloatArray {
        val hop = fm * HOP_MS / 1000
        val nT = f0.size
        if (nT == 0 || x.size < hop * 4) return x
        fun idx(pos: Int) = min(nT - 1, max(0, pos / hop))
        fun periodo(pos: Int): Int { val f = f0[idx(pos)]; return if (f > 0f) (fm / f).roundToInt() else hop }
        val marcas = marcasAnalisis(x, fm, f0)
        val y = FloatArray(x.size); val w = FloatArray(x.size)
        var ts = marcas[0]
        var k = 0
        while (ts < x.size) {
            while (k + 1 < marcas.size && abs(marcas[k + 1] - ts) <= abs(marcas[k] - ts)) k++
            val m = marcas[k]
            val t = max(8, periodo(m))
            val i = idx(ts)
            val razon = if (f0[i] > 0f && obj[i] > 0f) (obj[i] / f0[i]).toDouble().coerceIn(0.35, 2.8) else 1.0
            for (j in -t until t) {
                val src = m + j; val dst = ts + j
                if (src < 0 || src >= x.size || dst < 0 || dst >= x.size) continue
                val v = (0.5 + 0.5 * cos(PI * j / t)).toFloat()
                y[dst] += x[src] * v; w[dst] += v
            }
            ts += max(8, (t / razon).roundToInt())
        }
        for (i in y.indices) y[i] = if (w[i] > 0.2f) y[i] / w[i] else x[i]
        return y
    }

    fun afinar(x: FloatArray, fm: Int, modo: Int, a: Float, op: Opciones = Opciones()): FloatArray {
        if (x.size < fm / 5) return x
        val f0 = contorno(x, fm)
        val obj = objetivos(f0, modo, a.coerceIn(0f, 1f), op)
        return psola(x, fm, f0, obj)
    }

    /** Voz susurrada: misma envolvente espectral, fase aleatoria. */
    fun susurro(x: FloatArray, fm: Int, a: Float): FloatArray {
        val n = 512; val salto = n / 4
        if (x.size < n) return x
        val r = Random(x.size * 31L + 7L)
        val win = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val acum = DoubleArray(x.size + 2 * n); val pesos = DoubleArray(x.size + 2 * n)
        val re = DoubleArray(n); val im = DoubleArray(n)
        var pos = -n / 2
        while (pos < x.size) {
            for (j in 0 until n) { val i = pos + j; re[j] = if (i in x.indices) x[i] * win[j] else 0.0; im[j] = 0.0 }
            EfectosExtra.fft(re, im, false)
            for (b in 1 until n / 2) {
                val m = sqrt(re[b] * re[b] + im[b] * im[b]); val f = r.nextDouble() * 2 * PI
                re[b] = m * cos(f); im[b] = m * sin(f); re[n - b] = re[b]; im[n - b] = -im[b]
            }
            re[0] = abs(re[0]); im[0] = 0.0; re[n / 2] = abs(re[n / 2]); im[n / 2] = 0.0
            EfectosExtra.fft(re, im, true)
            for (j in 0 until n) { val i = pos + j; if (i in x.indices) { acum[i] += re[j] * win[j]; pesos[i] += win[j] * win[j] } }
            pos += salto
        }
        val w = FloatArray(x.size) { i -> if (pesos[i] > 1e-6) (acum[i] / pesos[i]).toFloat() else 0f }
        return EfectosExtra.mezclaPotencia(x, w, a)
    }

    // ====================================================================== MODO CANTO (1.6.0)

    /** Partitura y ajustes del modo canto. Las notas son números MIDI (60 = Do central) y las duraciones, en pulsos. */
    class Cancion(
        val notas: IntArray = intArrayOf(60, 64, 67, 72), val pulsos: FloatArray = floatArrayOf(1f, 1f, 1f, 1f),
        val bpm: Float = 100f, val correccionMs: Float = 40f, val vibratoCents: Float = 30f, val vibratoHz: Float = 5.5f,
        val vibratoRetrasoMs: Float = 250f, val transpon: Float = 0f, val repetir: Boolean = true,
        val ritmo: Float = 1f, val silabas: Float = 0.5f, val fuerza: Float = 1f
    )

    /** "60:1 62:0.5 64:2" -> notas y pulsos. Lo que no se entiende se ignora; máximo 256 notas. */
    fun parsearPartitura(s: String): Pair<IntArray, FloatArray> {
        val n = ArrayList<Int>(); val d = ArrayList<Float>()
        for (t in s.trim().split(Regex("\\s+"))) {
            val p = t.split(":")
            if (p.size != 2) continue
            val m = p[0].toIntOrNull() ?: continue
            val b = p[1].toFloatOrNull() ?: continue
            if (m !in 24..108 || b < 0.125f || b > 16f) continue
            n.add(m); d.add(b)
            if (n.size >= 256) break
        }
        return Pair(n.toIntArray(), d.toFloatArray())
    }

    fun cancion(
        partitura: String, bpm: Float, correccionMs: Float, vibratoCents: Float, vibratoHz: Float, vibratoRetrasoMs: Float,
        transpon: Float, repetir: Boolean, ritmo: Float, silabas: Float, fuerza: Float
    ): Cancion {
        val (n, d) = parsearPartitura(partitura)
        val base = Cancion()
        return Cancion(
            if (n.isEmpty()) base.notas else n, if (n.isEmpty()) base.pulsos else d,
            bpm.coerceIn(30f, 240f), correccionMs.coerceIn(0f, 400f), vibratoCents.coerceIn(0f, 150f), vibratoHz.coerceIn(2f, 9f),
            vibratoRetrasoMs.coerceIn(0f, 1500f), transpon.coerceIn(-12f, 12f), repetir, ritmo.coerceIn(0f, 1f),
            silabas.coerceIn(0f, 1f), fuerza.coerceIn(0f, 1f)
        )
    }

    /** Núcleos silábicos: tramos con voz, partidos por caídas de energía. Devuelve pares (primera trama, trama final exclusiva). */
    fun nucleos(x: FloatArray, fm: Int, f0: FloatArray, sensibilidad: Float): List<IntArray> {
        val hop = fm * HOP_MS / 1000
        val nT = f0.size
        val en = FloatArray(nT) { t -> var s = 0.0; for (i in t * hop until min(x.size, (t + 1) * hop)) s += x[i].toDouble() * x[i]; sqrt(s / hop).toFloat() }
        val voz = BooleanArray(nT) { f0[it] > 0f }
        // se rellenan huecos de hasta 3 tramas dentro de un mismo tramo con voz
        var t = 0
        while (t < nT) {
            if (!voz[t]) {
                var e = t; while (e < nT && !voz[e]) e++
                if (t > 0 && e < nT && e - t <= 3) for (i in t until e) voz[i] = true
                t = e
            } else t++
        }
        val ratio = 0.30f + 0.45f * sensibilidad
        val res = ArrayList<IntArray>()
        t = 0
        while (t < nT) {
            if (!voz[t]) { t++; continue }
            var fin = t; while (fin < nT && voz[fin]) fin++
            if (fin - t >= 4) {
                var ini = t; var pico = en[t]; var valle = Float.MAX_VALUE; var iv = -1
                for (i in t until fin) {
                    val v = en[i]
                    if (v > pico) { pico = v; valle = Float.MAX_VALUE; iv = -1 }
                    if (v < valle && v < ratio * pico) { valle = v; iv = i }
                    // la energía vuelve a subir tras un valle claro: ahí empieza otra sílaba
                    if (iv >= 0 && v > valle * 1.8f && iv - ini >= 6 && fin - iv >= 6) {
                        res.add(intArrayOf(ini, iv)); ini = iv; pico = v; valle = Float.MAX_VALUE; iv = -1
                    }
                }
                res.add(intArrayOf(ini, fin))
            }
            t = fin
        }
        return res
    }

    private fun mediaMidi(f0: FloatArray): Double {
        val v = f0.filter { it > 0f }.map { aMidi(it) }.sorted()
        return if (v.isEmpty()) 57.0 else v[v.size / 2]
    }

    /** Hace que la voz hable «cantando» la partitura: una nota por sílaba, vocales alargadas al ritmo de la partitura. */
    fun cantar(x: FloatArray, fm: Int, c: Cancion): FloatArray {
        if (x.size < fm / 5) return x
        val f0 = contorno(x, fm)
        val hop = fm * HOP_MS / 1000
        val nT = f0.size
        val nuc = nucleos(x, fm, f0, c.silabas)
        if (nuc.isEmpty() || nT < 8) return x
        fun idx(pos: Int) = min(nT - 1, max(0, pos / hop))
        // la melodía se lleva a la octava de la voz (si no, un tono muy lejano suena fatal con PSOLA)
        val media = c.notas.average()
        val desplazOct = 12.0 * ((mediaMidi(f0) - media) / 12.0).roundToInt()
        val delta = desplazOct + c.transpon

        // --- tramos de la línea de tiempo: (inicio entrada, largo entrada, inicio salida, largo salida, nota o -1)
        val eIn = ArrayList<Int>(); val lIn = ArrayList<Int>(); val eOut = ArrayList<Int>(); val lOut = ArrayList<Int>(); val nota = ArrayList<Int>()
        var cursorIn = 0; var cursorOut = 0; var k = 0
        for (nu in nuc) {
            val s0 = nu[0] * hop; val s1 = min(x.size, nu[1] * hop)
            if (s0 > cursorIn) { eIn.add(cursorIn); lIn.add(s0 - cursorIn); eOut.add(cursorOut); lOut.add(s0 - cursorIn); nota.add(-1); cursorOut += s0 - cursorIn }
            val largo = s1 - s0
            val tiene = c.repetir || k < c.notas.size
            val idxNota = if (c.repetir) k % c.notas.size else min(k, c.notas.size - 1)
            val destino = if (tiene) (c.pulsos[idxNota] * 60.0 / c.bpm * fm).toInt() else largo
            val salida = if (tiene) max((largo * 0.5).toInt(), (largo + (destino - largo) * c.ritmo).roundToInt()) else largo
            eIn.add(s0); lIn.add(largo); eOut.add(cursorOut); lOut.add(salida); nota.add(if (tiene) c.notas[idxNota] else -1)
            cursorOut += salida; cursorIn = s1; k++
        }
        if (cursorIn < x.size) { eIn.add(cursorIn); lIn.add(x.size - cursorIn); eOut.add(cursorOut); lOut.add(x.size - cursorIn); nota.add(-1); cursorOut += x.size - cursorIn }

        val marcas = marcasAnalisis(x, fm, f0)
        val y = FloatArray(cursorOut + 4 * fm / 100); val w = FloatArray(y.size)
        var km = 0
        var prevMidi = Double.NaN
        val tau = max(1e-4, c.correccionMs / 1000.0 / 3.0)
        for (s in eIn.indices) {
            val o0 = eOut[s]; val oL = lOut[s]
            var ts = o0
            while (ts < o0 + oL) {
                val local = (ts - o0).toDouble() / oL
                val tIn = (eIn[s] + local * lIn[s]).toInt().coerceIn(0, x.size - 1)
                while (km + 1 < marcas.size && abs(marcas[km + 1] - tIn) <= abs(marcas[km] - tIn)) km++
                val m = marcas[km]
                val fa = f0[idx(m)]
                val tA = max(8, if (fa > 0f) (fm / fa).roundToInt() else hop)
                var razon = 1.0
                if (nota[s] >= 0 && f0[idx(tIn)] > 0f) {
                    val objetivo = nota[s] + delta
                    val tSeg = (ts - o0).toDouble() / fm
                    if (prevMidi.isNaN()) prevMidi = objetivo
                    var midi = objetivo + (prevMidi - objetivo) * exp(-tSeg / tau)
                    if (c.vibratoCents > 0f) {
                        val tv = tSeg - c.vibratoRetrasoMs / 1000.0
                        if (tv > 0) midi += c.vibratoCents / 100.0 * min(1.0, tv / 0.15) * sin(2 * PI * c.vibratoHz * tv)
                    }
                    val fIn = f0[idx(tIn)].toDouble()
                    val fObj = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
                    razon = (fIn * (fObj / fIn).pow(c.fuerza.toDouble()) / fIn).coerceIn(0.35, 2.8)
                }
                for (j in -tA until tA) {
                    val src = m + j; val dst = ts + j
                    if (src < 0 || src >= x.size || dst < 0 || dst >= y.size) continue
                    val v = (0.5 + 0.5 * cos(PI * j / tA)).toFloat()
                    y[dst] += x[src] * v; w[dst] += v
                }
                ts += max(8, (tA / razon).roundToInt())
            }
            if (nota[s] >= 0) prevMidi = nota[s] + delta
        }
        val sal = FloatArray(cursorOut)
        for (i in sal.indices) sal[i] = if (w[i] > 0.2f) y[i] / w[i] else 0f
        return sal
    }
}
