package com.optimo.voces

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
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import java.util.Random

/**
 * Efectos de carácter, entornos acústicos, ecualizadores de dispositivo y cambio de tono sin cambiar la velocidad.
 * Lógica pura (sin Android), escrita desde cero: las ideas y los valores orientativos (frecuencias, tiempos de reverberación) se
 * inspiran en el catálogo de efectos de Tsubaki, pero no se ha copiado su código.
 *
 * Todo lo que mezcla un resultado con el original usa "mezcla de igual potencia": se ajusta el nivel del efecto al del original
 * antes de mezclar, para que subir la intensidad cambie el carácter y no el volumen.
 */
object EfectosExtra {

    // ---------------------------------------------------------------- catálogos (los ids los usa también la interfaz)

    class Item(val id: String, val nombre: String)

    val EFECTOS = listOf(
        Item("telefono", "Teléfono"), Item("g711mu", "Línea digital (µ-law)"), Item("g711a", "Línea digital (A-law)"),
        Item("radiotactica", "Radio táctica"), Item("radiofm", "Radio FM"), Item("cinta", "Cinta de casete"),
        Item("flanger", "Flanger"), Item("armonizador", "Armonizador (acorde)"), Item("robotespectral", "Robot espectral"),
        Item("glitch", "Fallo digital"), Item("autotune", "Autotune (notas de la escala)"),
        Item("melodia", "Melodía cantarina"), Item("susurro", "Susurro"), Item("cantar", "Modo canto (partitura)")
    )

    val ENTORNOS = listOf(
        Item("sala", "Habitación"), Item("salon", "Salón"), Item("bano", "Baño"), Item("escenario", "Escenario"),
        Item("auditorio", "Sala de conciertos"), Item("hangar", "Hangar"), Item("catedral", "Catedral"), Item("estadio", "Estadio"),
        Item("mazmorra", "Mazmorra"), Item("tunel", "Túnel"), Item("cueva", "Cueva"), Item("alcantarilla", "Alcantarilla"),
        Item("callejon", "Callejón"), Item("bosque", "Bosque"), Item("canon", "Cañón"), Item("piscina", "Piscina"),
        Item("bajoagua", "Bajo el agua"), Item("aguaprofunda", "Aguas profundas"), Item("apagada", "Tras una pared"),
        Item("interior", "Voz interior"), Item("reverb", "Reverberación"), Item("eco", "Eco"), Item("dobleeco", "Doble eco")
    )

    val ECUALIZADORES = listOf(
        Item("reloj", "Reloj / pulsera"), Item("movil", "Altavoz de móvil"), Item("auriculares", "Auriculares"),
        Item("bt-peq", "Altavoz bluetooth pequeño"), Item("bt-med", "Altavoz bluetooth mediano"),
        Item("cine-casa", "Equipo de música"), Item("coche", "Coche"), Item("telefonia", "Línea telefónica")
    )

    fun efectoValido(id: String) = EFECTOS.any { it.id == id }
    fun entornoValido(id: String) = ENTORNOS.any { it.id == id }
    fun ecualizadorValido(id: String) = ECUALIZADORES.any { it.id == id }

    // ---------------------------------------------------------------- filtros generales (RBJ)

    private fun filtrar(x: FloatArray, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): FloatArray {
        val y = FloatArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val xi = x[i].toDouble()
            val yi = b0 * xi + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = xi; y2 = y1; y1 = yi
            y[i] = yi.toFloat()
        }
        return y
    }

    private fun frec(fm: Int, f: Double) = f.coerceIn(10.0, 0.45 * fm)

    fun pasoBajo(x: FloatArray, fm: Int, f: Double, q: Double = 0.7071): FloatArray {
        val w0 = 2 * PI * frec(fm, f) / fm; val c = cos(w0); val al = sin(w0) / (2 * q); val a0 = 1 + al
        return filtrar(x, (1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
    }

    fun pasoAlto(x: FloatArray, fm: Int, f: Double, q: Double = 0.7071): FloatArray {
        val w0 = 2 * PI * frec(fm, f) / fm; val c = cos(w0); val al = sin(w0) / (2 * q); val a0 = 1 + al
        return filtrar(x, (1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
    }

    /** Realce o recorte de una banda alrededor de [f] (campana). */
    fun pico(x: FloatArray, fm: Int, f: Double, q: Double, gananciaDb: Double): FloatArray {
        if (f >= 0.45 * fm) return x
        val w0 = 2 * PI * f / fm; val c = cos(w0); val al = sin(w0) / (2 * q); val a = 10.0.pow(gananciaDb / 40.0)
        val a0 = 1 + al / a
        return filtrar(x, (1 + al * a) / a0, -2 * c / a0, (1 - al * a) / a0, -2 * c / a0, (1 - al / a) / a0)
    }

    // ---------------------------------------------------------------- utilidades

    private fun rms(x: FloatArray): Double {
        if (x.isEmpty()) return 0.0
        var s = 0.0
        for (v in x) s += v.toDouble() * v
        return sqrt(s / x.size)
    }

    /** Mezcla [seco] y [mojado] (misma longitud o más largo) a igual potencia: a = 0 -> solo seco; a = 1 -> solo efecto. */
    fun mezclaPotencia(seco: FloatArray, mojado: FloatArray, a: Float): FloatArray {
        val rs = rms(seco); val rm = rms(mojado)
        val g = if (rm > 1e-6 && rs > 1e-6) (rs / rm).coerceIn(0.25, 4.0).toFloat() else 1f
        val n = max(seco.size, mojado.size)
        val y = FloatArray(n)
        for (i in 0 until n) {
            val s = if (i < seco.size) seco[i] else 0f
            val m = if (i < mojado.size) mojado[i] * g else 0f
            y[i] = s * (1f - a) + m * a
        }
        return y
    }

    private fun ajustarLongitud(x: FloatArray, n: Int): FloatArray =
        if (x.size == n) x else FloatArray(n).also { System.arraycopy(x, 0, it, 0, min(n, x.size)) }

    private fun semilla(x: FloatArray) = Random(x.size * 31L + 7L)

    private fun ruido(n: Int, r: Random): FloatArray = FloatArray(n) { (r.nextFloat() * 2f - 1f) }

    /** Compresor de pico: [umbral] 0..1, [ratio] ≥ 1. */
    fun comprimir(x: FloatArray, fm: Int, umbral: Float, ratio: Float, ataqueMs: Float, liberaMs: Float, makeup: Float): FloatArray {
        val ca = 1.0 - exp(-1.0 / (max(0.1f, ataqueMs) * 0.001 * fm))
        val cr = 1.0 - exp(-1.0 / (max(1f, liberaMs) * 0.001 * fm))
        var env = 0.0
        val y = FloatArray(x.size)
        for (i in x.indices) {
            val a = abs(x[i]).toDouble()
            env += (if (a > env) ca else cr) * (a - env)
            val g = if (env > umbral) (umbral + (env - umbral) / ratio) / env else 1.0
            y[i] = (x[i] * g * makeup).toFloat()
        }
        return y
    }

    /** Lee [x] con un retardo variable (ms) mediante interpolación lineal. [retardo] devuelve el retardo en muestras para cada i. */
    private inline fun retardoVariable(x: FloatArray, retardo: (Int) -> Double): FloatArray {
        val y = FloatArray(x.size)
        for (i in x.indices) {
            val t = i - retardo(i)
            if (t < 0.0) { y[i] = 0f; continue }
            val k = floor(t).toInt()
            val f = (t - k).toFloat()
            val a = x[min(k, x.size - 1)]
            val b = x[min(k + 1, x.size - 1)]
            y[i] = a + (b - a) * f
        }
        return y
    }

    // ---------------------------------------------------------------- cambio de tono sin cambiar la duración (WSOLA)

    /** Estira o encoge [x] en el tiempo sin cambiar el tono. [factor] = duración de salida / duración de entrada. */
    fun estirar(x: FloatArray, fm: Int, factor: Double): FloatArray {
        if (x.size < 64 || abs(factor - 1.0) < 1e-4) return x
        val w = ((0.03 * fm).toInt() / 2) * 2          // ventana ~30 ms, par
        if (x.size < 2 * w) return x
        val hs = w / 2
        val ha = hs / factor
        val delta = (0.012 * fm).toInt()
        val salida = (x.size * factor).toInt()
        val out = FloatArray(salida + 2 * w)
        val norm = FloatArray(salida + 2 * w)
        val win = FloatArray(w) { (0.5 - 0.5 * cos(2.0 * PI * it / w)).toFloat() }
        var previo = 0
        // primer trozo tal cual
        for (j in 0 until w) { out[j] += x[j] * win[j]; norm[j] += win[j] }
        var k = 1
        while (true) {
            val posSalida = k * hs
            if (posSalida >= salida) break
            val nominal = (k * ha).roundToInt()
            if (nominal + w >= x.size) break
            val objetivo = previo + hs
            var mejor = nominal.coerceIn(0, x.size - w)
            if (objetivo + w < x.size) {
                var mejorC = -1e30
                val desde = max(0, nominal - delta)
                val hasta = min(x.size - w, nominal + delta)
                var s = desde
                while (s <= hasta) {
                    var c = 0.0
                    var j = 0
                    while (j < w) { c += x[s + j].toDouble() * x[objetivo + j]; j += 2 }
                    if (c > mejorC) { mejorC = c; mejor = s }
                    s++
                }
            }
            for (j in 0 until w) {
                val o = posSalida + j
                if (o >= out.size) break
                out[o] += x[mejor + j] * win[j]; norm[o] += win[j]
            }
            previo = mejor
            k++
        }
        val y = FloatArray(salida)
        for (i in 0 until salida) y[i] = if (norm[i] > 0.05f) out[i] / norm[i] else out[i]
        return y
    }

    /** Sube o baja el tono [semitonos] conservando duración y, en lo posible, el ritmo. */
    fun cambiarTono(x: FloatArray, fm: Int, semitonos: Float): FloatArray {
        if (abs(semitonos) < 0.05f || x.size < 256) return x
        val r = 2.0.pow(semitonos / 12.0)
        val y = estirar(Efectos.remuestrear(x, fm, r), fm, r)
        return ajustarLongitud(y, x.size)
    }

    // ---------------------------------------------------------------- FFT (potencia de 2)

    internal fun fft(re: DoubleArray, im: DoubleArray, inversa: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val tr = re[i]; re[i] = re[j]; re[j] = tr; val ti = im[i]; im[i] = im[j]; im[j] = ti }
        }
        var len = 2
        while (len <= n) {
            val ang = 2 * PI / len * (if (inversa) 1 else -1)
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
        if (inversa) {
            val inv = 1.0 / n
            for (i in 0 until n) { re[i] = re[i] * inv; im[i] = im[i] * inv }
        }
    }

    // ---------------------------------------------------------------- efectos de carácter

    /** Aplica el efecto [id] con intensidad [a] (0..1). Mantiene la longitud del audio. */
    fun efecto(x: FloatArray, fm: Int, id: String, a: Float, canto: Canto.Opciones = Canto.Opciones()): FloatArray {
        val k = a.coerceIn(0f, 1f)
        if (k < 0.01f || x.isEmpty()) return x
        val y = when (id) {
            "telefono" -> telefono(x, fm, k)
            "g711mu" -> g711(x, fm, k, true)
            "g711a" -> g711(x, fm, k, false)
            "radiotactica" -> radioTactica(x, fm, k)
            "radiofm" -> radioFm(x, fm, k)
            "cinta" -> cinta(x, fm, k)
            "flanger" -> flanger(x, fm, k)
            "armonizador" -> armonizador(x, fm, k)
            "robotespectral" -> robotEspectral(x, fm, k)
            "glitch" -> glitch(x, fm, k)
            "autotune" -> Canto.afinar(x, fm, 0, k, canto)
            "melodia" -> Canto.afinar(x, fm, 1, k, canto)
            "susurro" -> Canto.susurro(x, fm, k)
            else -> x
        }
        return ajustarLongitud(y, x.size)
    }

    fun telefono(x: FloatArray, fm: Int, a: Float): FloatArray {
        var w = pasoAlto(x, fm, 380.0, 1.0)
        w = pico(w, fm, 820.0, 6.0, 6.0); w = pico(w, fm, 950.0, 4.5, 5.0); w = pico(w, fm, 1800.0, 2.2, 4.0)
        w = pasoBajo(pasoBajo(w, fm, 3400.0), fm, 3400.0)
        val drive = 1f + 2.5f * a
        val t = tanh(drive.toDouble()).toFloat()
        val r = semilla(x)
        val linea = pasoBajo(ruido(w.size, r), fm, 3000.0)
        for (i in w.indices) w[i] = tanh((w[i] * drive).toDouble()).toFloat() / t + linea[i] * (0.004f + 0.02f * a)
        return mezclaPotencia(x, w, a)
    }

    private fun leyMu(v: Float, bits: Int): Float {
        val niveles = ((1 shl (bits - 1)) - 1).toFloat()
        val c = sign(v) * (ln(1.0 + 255.0 * abs(v)) / ln(256.0)).toFloat()
        val q = (c * niveles).roundToInt() / niveles
        return sign(q) * ((256.0.pow(abs(q).toDouble()) - 1.0) / 255.0).toFloat()
    }

    private fun leyA(v: Float, bits: Int): Float {
        val aa = 87.6
        val niveles = ((1 shl (bits - 1)) - 1).toFloat()
        val m = abs(v).toDouble().coerceAtMost(1.0)
        val c = (if (m < 1.0 / aa) aa * m / (1 + ln(aa)) else (1 + ln(aa * m)) / (1 + ln(aa))).toFloat() * sign(v)
        val q = (c * niveles).roundToInt() / niveles
        val mq = abs(q).toDouble()
        val d = if (mq < 1.0 / (1 + ln(aa))) mq * (1 + ln(aa)) / aa else exp(mq * (1 + ln(aa)) - 1) / aa
        return sign(q) * d.toFloat()
    }

    /** Línea digital G.711: 8 kHz y compresión logarítmica de 8 bits. */
    fun g711(x: FloatArray, fm: Int, a: Float, mu: Boolean): FloatArray {
        if (fm < 8000) return x
        val ancho = pasoBajo(pasoBajo(x, fm, 3400.0), fm, 3400.0)
        val bajo = Efectos.remuestrear(ancho, fm, fm / 8000.0)
        val bits = 8
        for (i in bajo.indices) bajo[i] = if (mu) leyMu(bajo[i], bits) else leyA(bajo[i], bits)
        val alto = Efectos.remuestrear(bajo, 8000, 8000.0 / fm)
        return mezclaPotencia(x, ajustarLongitud(alto, x.size), a)
    }

    fun radioTactica(x: FloatArray, fm: Int, a: Float): FloatArray {
        var w = pasoAlto(x, fm, 320.0)
        w = pico(w, fm, 1100.0, 1.4, 3.0); w = pico(w, fm, 2100.0, 1.8, 5.0); w = pico(w, fm, 2800.0, 1.4, 3.0)
        w = pasoBajo(pasoBajo(w, fm, 3400.0), fm, 3400.0)
        for (i in w.indices) w[i] *= 2f
        w = comprimir(w, fm, 0.25f, 4f, 1f, 80f, 1f)
        // cuantificación gruesa de 6 bits con ley µ: el "crujido" de la radio digital
        for (i in w.indices) w[i] = leyMu(w[i].coerceIn(-1f, 1f), 6)
        w = pasoBajo(w, fm, 2400.0)
        val r = semilla(x)
        val siseo = pasoBajo(ruido(w.size, r), fm, 3200.0)
        for (i in w.indices) w[i] = tanh((w[i] * 1.4f).toDouble()).toFloat() * 0.75f + siseo[i] * 0.006f * a
        return mezclaPotencia(x, w, a)
    }

    fun radioFm(x: FloatArray, fm: Int, a: Float): FloatArray {
        var w = pasoAlto(x, fm, 100.0)
        w = pico(w, fm, 2500.0, 1.0, 3.0)
        w = pasoBajo(pasoBajo(w, fm, 7500.0), fm, 7500.0)
        w = comprimir(w, fm, 0.3f, 3f, 5f, 120f, 1.3f)
        for (i in w.indices) w[i] = Efectos.limitar(w[i])
        return mezclaPotencia(x, w, a)
    }

    fun cinta(x: FloatArray, fm: Int, a: Float): FloatArray {
        val base = 0.003 * fm
        val ms = fm / 1000.0
        var w = retardoVariable(x) { i ->
            val t = i.toDouble() / fm
            base + a * ms * (0.8 * sin(2 * PI * 0.4 * t) + 0.4 * sin(2 * PI * 0.124 * t + 1.0) + 0.15 * sin(2 * PI * 8.5 * t + 2.0))
        }
        w = pasoAlto(w, fm, 80.0)
        w = pasoBajo(w, fm, 7500.0 - 3200.0 * a)
        val drive = 1.0 + 1.5 * a
        for (i in w.indices) w[i] = (tanh(drive * w[i]) / tanh(drive)).toFloat()
        w = comprimir(w, fm, 0.38f, 3.5f, 2f, 200f, 0.9f)
        val r = semilla(x)
        val siseo = pasoBajo(pasoAlto(ruido(w.size, r), fm, 1400.0), fm, 9000.0)
        val nivel = 0.0025f + 0.0075f * a
        val rec = mezclaPotencia(x, w, a)
        for (i in rec.indices) rec[i] += siseo[min(i, siseo.size - 1)] * nivel * 2f * a
        return rec
    }

    fun flanger(x: FloatArray, fm: Int, a: Float): FloatArray {
        val buf = FloatArray(x.size)
        val base = 0.0017 * fm
        val prof = 0.0011 * fm
        val fb = 0.75f * a
        val y = FloatArray(x.size)
        for (i in x.indices) {
            val d = base + prof * sin(2 * PI * 0.45 * i / fm)
            val t = i - d
            var retrasada = 0f
            if (t >= 0.0) {
                val k = floor(t).toInt(); val f = (t - k).toFloat()
                val p = buf[k]; val q = if (k + 1 < i) buf[k + 1] else buf[k]
                retrasada = p + (q - p) * f
            }
            buf[i] = x[i] + fb * retrasada
            y[i] = x[i] + 0.72f * a * retrasada
        }
        val g = 1f / (1f + 0.5f * a)
        for (i in y.indices) y[i] *= g
        return y
    }

    fun armonizador(x: FloatArray, fm: Int, a: Float): FloatArray {
        val v1 = retardoVariable(cambiarTono(x, fm, 4f)) { 0.012 * fm }
        val v2 = retardoVariable(cambiarTono(x, fm, 7f)) { 0.022 * fm }
        val y = FloatArray(x.size)
        val g = 1f / (1f + 0.5f * a)
        for (i in x.indices) y[i] = (x[i] + a * 0.55f * v1[i] + a * 0.45f * v2[i]) * g
        return y
    }

    /** Pone todas las fases a cero fotograma a fotograma: la voz queda monótona y metálica (altura fija ~140 Hz). */
    fun robotEspectral(x: FloatArray, fm: Int, a: Float): FloatArray {
        val n = 1024
        val salto = max(32, (fm / 140.0).roundToInt())
        if (x.size < n) return x
        val win = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val total = x.size + 2 * n
        val acum = DoubleArray(total)
        val pesos = DoubleArray(total)
        val re = DoubleArray(n); val im = DoubleArray(n)
        var pos = -n / 2
        while (pos < x.size) {
            for (j in 0 until n) {
                val idx = pos + j
                re[j] = if (idx in x.indices) x[idx] * win[j] else 0.0
                im[j] = 0.0
            }
            fft(re, im, false)
            for (j in 0 until n) { re[j] = sqrt(re[j] * re[j] + im[j] * im[j]); im[j] = 0.0 }
            fft(re, im, true)                  // espectro de fase cero -> pulso simétrico en el índice 0
            for (j in 0 until n) {
                val v = re[(j + n / 2) % n]    // se centra el pulso en el fotograma
                val idx = pos + j
                if (idx in 0 until total) { acum[idx] += v * win[j]; pesos[idx] += win[j] * win[j] }
            }
            pos += salto
        }
        val w = FloatArray(x.size) { i -> if (pesos[i] > 1e-6) (acum[i] / pesos[i]).toFloat() else 0f }
        return mezclaPotencia(x, w, a)
    }

    /** Tartamudeos de sonido digital estropeado: repite 5-33 ms del audio durante unas décimas de segundo. */
    fun glitch(x: FloatArray, fm: Int, a: Float): FloatArray {
        val y = x.copyOf()
        val r = semilla(x)
        val ventana = max(1, fm / 100)
        var i = ventana
        var enfriar = 0
        while (i + ventana < x.size) {
            if (enfriar > 0) { enfriar -= ventana; i += ventana; continue }
            var e = 0.0
            for (j in i until i + ventana) e += x[j].toDouble() * x[j]
            e = sqrt(e / ventana)
            if (e > 0.02 && r.nextFloat() < 0.01f + 0.03f * a) {
                val largo = ((5 + r.nextInt(29)) * fm / 1000).coerceAtLeast(8)
                val dur = ((60 + r.nextInt(400) * a) * fm / 1000).toInt().coerceAtMost(x.size - i)
                if (i >= largo && dur > largo) {
                    val fin = max(1, 2 * fm / 1000)
                    val sal = max(1, 25 * fm / 1000)
                    for (k in 0 until dur) {
                        val bucle = x[i - largo + (k % largo)]
                        val w = min(1f, min(k / fin.toFloat(), (dur - k) / sal.toFloat()))
                        y[i + k] = x[i + k] * (1f - w) + bucle * w
                    }
                    enfriar = ((200 + r.nextInt(200)) * fm / 1000) + dur
                    i += dur
                    continue
                }
            }
            i += ventana
        }
        return y
    }

    // ---------------------------------------------------------------- entornos

    /**
     * Reverberación tipo Freeverb con tiempo de reverberación [t60] (segundos) y [predelayMs]. Devuelve solo la parte húmeda
     * (más larga que la entrada: lleva la cola).
     */
    fun reverbT60(x: FloatArray, fm: Int, t60: Double, amort: Double, predelayMs: Double): FloatArray {
        val combs = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        val aps = intArrayOf(556, 441, 341, 225)
        val escala = fm / 44100.0
        val cola = min(t60 * 1.1 + 0.2, 8.0)
        val pre = (predelayMs * fm / 1000.0).toInt()
        val n = x.size + pre + (cola * fm).toInt()
        val cb = Array(combs.size) { FloatArray(max(1, (combs[it] * escala).toInt())) }
        val g = DoubleArray(combs.size) { 10.0.pow(-3.0 * cb[it].size / (fm * t60.coerceAtLeast(0.05))) }
        var energia = 0.0
        for (v in g) energia += 1.0 / (1.0 - v * v)
        val norma = (0.8 / sqrt(energia)).toFloat()
        val ci = IntArray(combs.size); val cf = FloatArray(combs.size)
        val ab = Array(aps.size) { FloatArray(max(1, (aps[it] * escala).toInt())) }
        val ai = IntArray(aps.size)
        val am = (0.55 * amort.coerceIn(0.0, 1.0)).toFloat()
        val y = FloatArray(n)
        for (i in 0 until n) {
            val src = i - pre
            val ent = if (src >= 0 && src < x.size) x[src] else 0f
            var suma = 0f
            for (c in cb.indices) {
                val buf = cb[c]
                val sal = buf[ci[c]]
                cf[c] = sal * (1f - am) + cf[c] * am
                buf[ci[c]] = ent + cf[c] * g[c].toFloat()
                ci[c] = (ci[c] + 1) % buf.size
                suma += sal
            }
            var s = suma
            for (k in ab.indices) {             // pasa-todo de Schroeder (ganancia 1 a todas las frecuencias)
                val buf = ab[k]
                val prev = buf[ai[k]]
                val v = s + 0.5f * prev
                buf[ai[k]] = v
                ai[k] = (ai[k] + 1) % buf.size
                s = -0.5f * v + prev
            }
            y[i] = s * norma
        }
        return y
    }

    private fun sumar(seco: FloatArray, humedo: FloatArray, mezcla: Float): FloatArray {
        val n = max(seco.size, humedo.size)
        val y = FloatArray(n)
        for (i in 0 until n) y[i] = (if (i < seco.size) seco[i] else 0f) + mezcla * (if (i < humedo.size) humedo[i] else 0f)
        return y
    }

    private fun ondulacion(x: FloatArray, fm: Int, ms: Double, hz: Double): FloatArray {
        val base = ms * 2 * fm / 1000.0
        return retardoVariable(x) { i -> base + ms * fm / 1000.0 * sin(2 * PI * hz * i / fm) }
    }

    /** Aplica el entorno [id] con intensidad [a] (0..1). Puede alargar el audio (cola de reverberación o eco). */
    fun entorno(x: FloatArray, fm: Int, id: String, a: Float): FloatArray {
        val k = a.coerceIn(0f, 1f)
        if (k < 0.01f || x.isEmpty()) return x
        return when (id) {
            "sala" -> sumar(x, reverbT60(x, fm, 0.45, 0.5, 5.0), 1.0f * k)
            "salon" -> sumar(x, reverbT60(x, fm, 0.3, 0.85, 4.0), 1.1f * k)
            "bano" -> sumar(x, reverbT60(x, fm, 1.5, 0.15, 7.0), 1.0f * k)
            "escenario" -> sumar(x, reverbT60(x, fm, 2.8, 0.45, 20.0), 1.0f * k)
            "auditorio" -> sumar(x, reverbT60(x, fm, 3.9, 0.3, 20.0), 1.0f * k)
            "hangar" -> sumar(x, reverbT60(x, fm, 8.0, 0.55, 25.0), 1.0f * k)
            "catedral" -> sumar(x, reverbT60(x, fm, 8.0, 0.6, 40.0), 1.0f * k)
            "estadio" -> {
                val r = sumar(x, reverbT60(x, fm, 6.0, 0.4, 45.0), 0.9f * k)
                Efectos.eco(r, fm, 320, 0.3f, 0.25f * k)
            }
            "mazmorra" -> sumar(x, reverbT60(x, fm, 1.2, 0.35, 10.0), 1.1f * k)
            "tunel" -> sumar(x, reverbT60(x, fm, 3.4, 0.3, 30.0), 1.0f * k)
            "cueva" -> sumar(x, reverbT60(x, fm, 2.9, 0.25, 25.0), 1.1f * k)
            "alcantarilla" -> sumar(x, pico(reverbT60(x, fm, 2.8, 0.55, 12.0), fm, 450.0, 2.0, 6.0), 1.1f * k)
            "callejon" -> sumar(x, reverbT60(x, fm, 1.5, 0.2, 15.0), 0.9f * k)
            "bosque" -> Efectos.eco(sumar(x, reverbT60(x, fm, 1.5, 0.8, 60.0), 0.7f * k), fm, 160, 0.3f, 0.3f * k)
            "canon" -> {
                val r = sumar(x, reverbT60(x, fm, 3.9, 0.5, 40.0), 0.7f * k)
                Efectos.eco(r, fm, 480, 0.45f, 0.45f * k)
            }
            "piscina" -> sumar(x, pico(reverbT60(x, fm, 2.8, 0.1, 20.0), fm, 3500.0, 1.0, 4.0), 1.0f * k)
            "bajoagua" -> {
                val seco = ondulacion(pasoBajo(pasoBajo(x, fm, 1200.0), fm, 1200.0), fm, 0.8, 1.2)
                sumar(mezclaPotencia(x, seco, k), reverbT60(seco, fm, 1.5, 0.9, 10.0), 0.5f * k)
            }
            "aguaprofunda" -> {
                val seco = ondulacion(pasoBajo(pasoBajo(x, fm, 500.0), fm, 500.0), fm, 1.2, 0.8)
                sumar(mezclaPotencia(x, seco, k), reverbT60(seco, fm, 2.5, 0.95, 15.0), 0.5f * k)
            }
            "apagada" -> mezclaPotencia(x, pasoBajo(pasoBajo(x, fm, 700.0, 0.8), fm, 700.0, 0.8), k)
            "interior" -> {
                val oscura = pico(pasoBajo(pasoBajo(x, fm, 2500.0), fm, 2500.0), fm, 250.0, 0.8, 3.0)
                sumar(mezclaPotencia(x, oscura, k), reverbT60(oscura, fm, 0.6, 0.9, 8.0), 0.35f * k)
            }
            "reverb" -> sumar(x, reverbT60(x, fm, 1.5, 0.4, 5.0), 1.0f * k)
            "eco" -> Efectos.eco(x, fm, 300, 0.5f, 0.7f * k)
            "dobleeco" -> Efectos.eco(Efectos.eco(x, fm, 220, 0.2f, 0.6f * k), fm, 520, 0.35f, 0.45f * k)
            else -> x
        }
    }

    // ---------------------------------------------------------------- ecualizadores de dispositivo

    /** Cómo suena la voz por distintos altavoces: pasa alto, pasa bajo y realces/recortes. */
    fun ecualizar(x: FloatArray, fm: Int, id: String): FloatArray {
        if (x.isEmpty()) return x
        var y = x
        fun cadena(pa: Double, pb: Double, bandas: List<Triple<Double, Double, Double>>) {
            y = pasoAlto(y, fm, pa)
            if (pb < 0.45 * fm) y = pasoBajo(y, fm, pb)
            for ((f, g, q) in bandas) y = pico(y, fm, f, q, g)
        }
        when (id) {
            "reloj" -> cadena(350.0, 5000.0, listOf(Triple(2500.0, 3.0, 1.0)))
            "movil" -> cadena(180.0, 8000.0, listOf(Triple(400.0, -2.0, 1.0), Triple(1500.0, 3.0, 1.0)))
            "auriculares" -> cadena(40.0, 18000.0, listOf(Triple(120.0, 1.5, 1.0), Triple(4500.0, 1.5, 1.0)))
            "bt-peq" -> cadena(120.0, 10000.0, listOf(Triple(250.0, 3.0, 1.0), Triple(800.0, -2.0, 1.0)))
            "bt-med" -> cadena(70.0, 14000.0, listOf(Triple(180.0, 2.0, 1.0), Triple(4000.0, 1.0, 1.0)))
            "cine-casa" -> cadena(30.0, 20000.0, listOf(Triple(100.0, 2.0, 1.0), Triple(900.0, -1.5, 1.0), Triple(6000.0, 2.0, 1.0)))
            "coche" -> cadena(90.0, 12000.0, listOf(Triple(180.0, 3.0, 1.0), Triple(3000.0, -2.0, 1.0)))
            "telefonia" -> cadena(300.0, 3400.0, listOf(Triple(1000.0, 3.0, 1.0)))
            else -> return x
        }
        return y
    }
}
