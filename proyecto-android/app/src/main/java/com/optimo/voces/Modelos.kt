package com.optimo.voces

import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File

/** Modelos de voz importados: filesDir/modelos/<id>/modelo.onnx + modelo.onnx.json. */
object Modelos {
    fun raiz(): File = File(Almacen.contexto().filesDir, "modelos")

    /** Ids de los modelos instalados. */
    fun lista(): List<String> =
        (raiz().listFiles() ?: emptyArray<File>()).filter { File(it, "modelo.onnx").exists() }.map { it.name }.sorted()

    fun borrar(id: String) {
        Neuronal.soltar()
        File(raiz(), id.replace("/", "").replace("..", "")).deleteRecursively()
    }

    private fun nombre(uri: Uri): String {
        val cr = Almacen.contexto().contentResolver
        val c = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        if (c != null) {
            c.use { if (it.moveToFirst()) return it.getString(0) ?: "" }
        }
        return uri.lastPathSegment ?: ""
    }

    /** Copia el par .onnx + .onnx.json elegido. Devuelve el mensaje para el usuario y si salió bien. */
    fun importar(uris: List<Uri>): Pair<Boolean, String> {
        val cr = Almacen.contexto().contentResolver
        var onnx: Uri? = null
        var json: Uri? = null
        var base = ""
        for (u in uris) {
            val n = nombre(u)
            if (n.endsWith(".onnx.json")) json = u
            else if (n.endsWith(".onnx")) { onnx = u; base = n.removeSuffix(".onnx") }
        }
        if (onnx == null || json == null) {
            return Pair(false, "Elige los dos archivos a la vez: el .onnx y el .onnx.json (mismo nombre).")
        }
        val id = base.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "modelo" }
        val dir = File(raiz(), id)
        try {
            Neuronal.soltar()
            dir.deleteRecursively()
            dir.mkdirs()
            cr.openInputStream(onnx)?.use { i -> File(dir, "modelo.onnx").outputStream().use { o -> i.copyTo(o) } }
                ?: throw IllegalStateException("No se pudo leer el .onnx")
            cr.openInputStream(json)?.use { i -> File(dir, "modelo.onnx.json").outputStream().use { o -> i.copyTo(o) } }
                ?: throw IllegalStateException("No se pudo leer el .json")
            val j = JSONObject(File(dir, "modelo.onnx.json").readText(Charsets.UTF_8))
            if (!j.has("phoneme_id_map")) throw IllegalStateException("El .json no es de una voz de Piper (falta phoneme_id_map)")
            val tipo = j.optString("phoneme_type", "")
            val aviso = if (tipo.isNotEmpty() && tipo != "text")
                " Aviso: se entrenó con fonemas «$tipo», no con los de la app; sonará peor. Entrena con el dataset exportado por la app (metadata_fonemas.csv)."
            else ""
            return Pair(true, "Modelo «$id» importado.$aviso")
        } catch (e: Exception) {
            dir.deleteRecursively()
            return Pair(false, "No se pudo importar: " + (e.message ?: e.javaClass.simpleName))
        }
    }
}
