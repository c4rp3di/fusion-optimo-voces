package com.optimo.voces

import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Dataset de la voz del usuario en formato "LJSpeech": wavs de 22 050 Hz, mono, 16 bits + un metadata.csv con "archivo|texto".
 * Es el formato que aceptan Piper y casi todos los entrenadores de voz. Solo usa java.io (se prueba en el ordenador).
 *
 * Disco: <raiz>/wavs/f0001.wav  y  <raiz>/textos/f0001.txt (la frase tal como se leyó).
 */
class Dataset(private val raiz: File) {
    private val wavs = File(raiz, "wavs")
    private val textos = File(raiz, "textos")

    class Grabacion(val idx: Int, val texto: String, val segundos: Float)

    init { wavs.mkdirs(); textos.mkdirs() }

    private fun nombre(idx: Int): String = String.format(Locale.ROOT, "f%04d", idx + 1)

    @Synchronized
    fun guardar(idx: Int, texto: String, prep: AudioUtil.Preparada) {
        File(wavs, nombre(idx) + ".wav").writeBytes(Wav.escribir16(22050, prep.muestras))
        File(textos, nombre(idx) + ".txt").writeText(texto, Charsets.UTF_8)
    }

    @Synchronized
    fun borrar(idx: Int) {
        File(wavs, nombre(idx) + ".wav").delete()
        File(textos, nombre(idx) + ".txt").delete()
    }

    @Synchronized
    fun borrarTodo() {
        wavs.listFiles()?.forEach { it.delete() }
        textos.listFiles()?.forEach { it.delete() }
    }

    @Synchronized
    fun leer(idx: Int): Pcm? {
        val f = File(wavs, nombre(idx) + ".wav")
        return if (f.exists()) Wav.leer(f.readBytes()) else null
    }

    @Synchronized
    fun listar(): List<Grabacion> {
        val out = ArrayList<Grabacion>()
        val archivos = wavs.listFiles() ?: return out
        for (f in archivos) {
            val n = f.name
            if (!n.startsWith("f") || !n.endsWith(".wav") || n.length != 9) continue
            val idx = (n.substring(1, 5).toIntOrNull() ?: continue) - 1
            val t = File(textos, n.removeSuffix(".wav") + ".txt")
            val texto = if (t.exists()) t.readText(Charsets.UTF_8) else ""
            out.add(Grabacion(idx, texto, (f.length() - 44).coerceAtLeast(0) / 2f / 22050f))
        }
        out.sortBy { it.idx }
        return out
    }

    fun minutos(): Float = listar().sumOf { it.segundos.toDouble() }.toFloat() / 60f

    private fun limpiar(t: String): String = t.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    /** Escribe un ZIP con wavs/, metadata.csv (archivo.wav|texto), metadata_ljspeech.csv (id|texto|texto) y LEEME.txt. */
    @Synchronized
    fun exportarZip(salida: OutputStream, fonemizar: ((String) -> String)? = null) {
        val lista = listar()
        val z = ZipOutputStream(salida)
        val csv = StringBuilder()
        val lj = StringBuilder()
        val fon = StringBuilder()
        for (g in lista) {
            val n = nombre(g.idx)
            val t = limpiar(g.texto)
            csv.append(n).append(".wav|").append(t).append('\n')
            lj.append(n).append('|').append(t).append('|').append(t).append('\n')
            if (fonemizar != null) fon.append(n).append(".wav|").append(limpiar(fonemizar(t))).append('\n')
            z.putNextEntry(ZipEntry("wavs/$n.wav"))
            z.write(File(wavs, "$n.wav").readBytes())
            z.closeEntry()
        }
        fun texto(nombre: String, contenido: String) {
            z.putNextEntry(ZipEntry(nombre)); z.write(contenido.toByteArray(Charsets.UTF_8)); z.closeEntry()
        }
        texto("metadata.csv", csv.toString())
        texto("metadata_ljspeech.csv", lj.toString())
        if (fonemizar != null) texto("metadata_fonemas.csv", fon.toString())
        texto(
            "LEEME.txt",
            "Dataset de voz generado con Optimo Voces\n" +
                "- wavs/: ${lista.size} grabaciones, 22050 Hz, mono, 16 bits, sin silencios largos.\n" +
                "- metadata.csv: archivo.wav|texto   (formato de Piper)\n" +
                "- metadata_ljspeech.csv: id|texto|texto   (formato LJSpeech clásico, por si tu entrenador lo pide así)\n" +
                "- metadata_fonemas.csv: archivo.wav|fonemas IPA (los mismos que usa la app en el móvil; entrena con --data.phoneme_type text)\n" +
                "Sube este ZIP a Colab/Kaggle y descomprímelo allí. Idioma: español.\n"
        )
        z.finish()
        z.flush()
    }
}
