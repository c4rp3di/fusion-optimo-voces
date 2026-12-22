package com.optimo.voces

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Perfiles de voz y ajustes, guardados en el almacenamiento privado de la app (filesDir/perfiles.json + SharedPreferences). */
object Almacen {
    private var app: Context? = null
    private var cache: MutableList<Perfil>? = null

    @Synchronized
    fun iniciar(c: Context) {
        if (app == null) app = c.applicationContext
    }

    fun contexto(): Context = ctx()
    private fun ctx(): Context = app ?: throw IllegalStateException("Almacen.iniciar() no se llamó")
    private fun archivo(): File = File(ctx().filesDir, "perfiles.json")
    private fun prefs() = ctx().getSharedPreferences("voces", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ perfiles

    private fun predefinidos(): MutableList<Perfil> = mutableListOf(
        Perfil(id = "natural", nombre = "Natural"),
        Perfil(id = "grave", nombre = "Grave", tamano = -4f, velocidad = 0.95f),
        Perfil(id = "aguda", nombre = "Aguda", tamano = 4f),
        Perfil(id = "ardilla", nombre = "Ardilla", tamano = 9f, velocidad = 1.1f),
        Perfil(id = "gigante", nombre = "Gigante", tamano = -9f, velocidad = 0.9f, reverbSala = 0.7f, reverbMezcla = 0.25f),
        Perfil(id = "robot", nombre = "Robot", robot = 0.85f, robotHz = 55f, coro = 0.3f, bits = 12),
        Perfil(id = "telefono", nombre = "Teléfono", pasoAlto = 400f, pasoBajo = 3200f, distorsion = 0.15f),
        Perfil(id = "radio", nombre = "Radio vieja", pasoAlto = 300f, pasoBajo = 4000f, distorsion = 0.35f, bits = 10),
        Perfil(id = "cueva", nombre = "Cueva", reverbSala = 1f, reverbMezcla = 0.6f, ecoMs = 380, ecoRep = 0.45f, ecoMezcla = 0.35f),
        Perfil(id = "demonio", nombre = "Demonio", tamano = -7f, velocidad = 0.9f, distorsion = 0.4f, robot = 0.25f, robotHz = 40f, reverbSala = 0.8f, reverbMezcla = 0.3f)
    )

    @Synchronized
    private fun lista(): MutableList<Perfil> {
        cache?.let { return it }
        val f = archivo()
        var l: MutableList<Perfil>? = null
        if (f.exists()) {
            try {
                val a = JSONArray(f.readText(Charsets.UTF_8))
                l = ArrayList()
                for (i in 0 until a.length()) l.add(deJson(a.getJSONObject(i)))
            } catch (e: Exception) { l = null }
        }
        if (l == null || l.isEmpty()) { l = predefinidos(); volcar(l) }
        cache = l
        return l
    }

    private fun volcar(l: List<Perfil>) {
        val a = JSONArray()
        for (p in l) a.put(aJson(p))
        archivo().writeText(a.toString(), Charsets.UTF_8)
    }

    @Synchronized fun perfiles(): List<Perfil> = lista().map { it.copia() }

    @Synchronized fun perfil(id: String?): Perfil? = lista().firstOrNull { it.id == id }?.copia()

    @Synchronized
    fun guardar(p: Perfil) {
        val l = lista()
        if (p.id.isBlank()) p.id = "p" + System.currentTimeMillis()
        p.id = p.id.replace("@", "_")
        val i = l.indexOfFirst { it.id == p.id }
        if (i >= 0) l[i] = p else l.add(p)
        volcar(l)
    }

    @Synchronized
    fun borrar(id: String) {
        val l = lista()
        if (l.size <= 1) return // siempre queda al menos una voz
        l.removeAll { it.id == id }
        volcar(l)
        if (activoId() == id) fijarActivo(l[0].id)
    }

    @Synchronized
    fun activoId(): String {
        val id = prefs().getString("activo", "") ?: ""
        val l = lista()
        return if (l.any { it.id == id }) id else l[0].id
    }

    @Synchronized fun activo(): Perfil = perfil(activoId()) ?: lista()[0].copia()

    @Synchronized fun fijarActivo(id: String) { prefs().edit().putString("activo", id).apply() }

    // ------------------------------------------------------------------ ajustes

    fun motorBase(): String = prefs().getString("motorBase", "") ?: ""
    fun fijarMotorBase(pk: String) { prefs().edit().putString("motorBase", pk).apply() }

    fun frasesPropias(): String = prefs().getString("frasesPropias", "") ?: ""
    fun guardarFrasesPropias(t: String) { prefs().edit().putString("frasesPropias", t).apply() }

    // ------------------------------------------------------------------ JSON

    private fun num(o: JSONObject, k: String, def: Float, mn: Float, mx: Float): Float {
        val v = o.optDouble(k, def.toDouble()).toFloat()
        return if (v.isNaN()) def else v.coerceIn(mn, mx)
    }

    fun aJson(p: Perfil): JSONObject {
        val o = JSONObject()
        o.put("id", p.id); o.put("nombre", p.nombre); o.put("vozBase", p.vozBase); o.put("modelo", p.modelo)
        o.put("velocidad", p.velocidad.toDouble()); o.put("tono", p.tono.toDouble()); o.put("tamano", p.tamano.toDouble())
        o.put("volumen", p.volumen.toDouble()); o.put("pasoAlto", p.pasoAlto.toDouble()); o.put("pasoBajo", p.pasoBajo.toDouble())
        o.put("distorsion", p.distorsion.toDouble()); o.put("bits", p.bits); o.put("reduccion", p.reduccion)
        o.put("robot", p.robot.toDouble()); o.put("robotHz", p.robotHz.toDouble()); o.put("coro", p.coro.toDouble())
        o.put("ecoMs", p.ecoMs); o.put("ecoRep", p.ecoRep.toDouble()); o.put("ecoMezcla", p.ecoMezcla.toDouble())
        o.put("reverbSala", p.reverbSala.toDouble()); o.put("reverbAmort", p.reverbAmort.toDouble()); o.put("reverbMezcla", p.reverbMezcla.toDouble())
        o.put("afinacion", p.afinacion.toDouble()); o.put("efecto", p.efecto); o.put("efectoInt", p.efectoInt.toDouble())
        o.put("entorno", p.entorno); o.put("entornoInt", p.entornoInt.toDouble()); o.put("ecualizador", p.ecualizador)
        o.put("limpiaRuido", p.limpiaRuido.toDouble()); o.put("puerta", p.puerta.toDouble())
        o.put("siseo", p.siseo.toDouble()); o.put("igualar", p.igualar.toDouble())
        o.put("expresividad", p.expresividad.toDouble()); o.put("variacionRitmo", p.variacionRitmo.toDouble())
        o.put("cantoEscala", p.cantoEscala); o.put("cantoMelodia", p.cantoMelodia)
        o.put("cantoPartitura", p.cantoPartitura); o.put("cantoBpm", p.cantoBpm.toDouble()); o.put("cantoCorreccionMs", p.cantoCorreccionMs.toDouble())
        o.put("cantoVibrato", p.cantoVibrato.toDouble()); o.put("cantoVibratoHz", p.cantoVibratoHz.toDouble()); o.put("cantoVibratoRetrasoMs", p.cantoVibratoRetrasoMs.toDouble())
        o.put("cantoRepetir", p.cantoRepetir); o.put("cantoRitmo", p.cantoRitmo.toDouble()); o.put("cantoSilabas", p.cantoSilabas.toDouble()); o.put("cantoHumanizar", p.cantoHumanizar.toDouble())
        o.put("cantoAplanar", p.cantoAplanar.toDouble()); o.put("cantoTranspon", p.cantoTranspon.toDouble()); o.put("cantoNotaMs", p.cantoNotaMs.toDouble())
        return o
    }

    fun deJson(o: JSONObject): Perfil {
        val d = Perfil()
        return Perfil(
            id = o.optString("id", ""),
            nombre = o.optString("nombre", d.nombre).ifBlank { d.nombre },
            vozBase = o.optString("vozBase", ""),
            velocidad = num(o, "velocidad", d.velocidad, 0.3f, 3f),
            tono = num(o, "tono", d.tono, 0.3f, 3f),
            tamano = num(o, "tamano", d.tamano, -12f, 12f),
            volumen = num(o, "volumen", d.volumen, 0.1f, 3f),
            pasoAlto = num(o, "pasoAlto", d.pasoAlto, 0f, 4000f),
            pasoBajo = num(o, "pasoBajo", d.pasoBajo, 0f, 20000f),
            distorsion = num(o, "distorsion", d.distorsion, 0f, 1f),
            bits = o.optInt("bits", d.bits).coerceIn(4, 16),
            reduccion = o.optInt("reduccion", d.reduccion).coerceIn(1, 16),
            robot = num(o, "robot", d.robot, 0f, 1f),
            robotHz = num(o, "robotHz", d.robotHz, 10f, 800f),
            coro = num(o, "coro", d.coro, 0f, 1f),
            ecoMs = o.optInt("ecoMs", d.ecoMs).coerceIn(30, 1500),
            ecoRep = num(o, "ecoRep", d.ecoRep, 0f, 0.9f),
            ecoMezcla = num(o, "ecoMezcla", d.ecoMezcla, 0f, 1f),
            reverbSala = num(o, "reverbSala", d.reverbSala, 0f, 1f),
            reverbAmort = num(o, "reverbAmort", d.reverbAmort, 0f, 1f),
            reverbMezcla = num(o, "reverbMezcla", d.reverbMezcla, 0f, 1f),
            modelo = o.optString("modelo", ""),
            afinacion = num(o, "afinacion", d.afinacion, -12f, 12f),
            efecto = o.optString("efecto", "").let { if (EfectosExtra.efectoValido(it)) it else "" },
            efectoInt = num(o, "efectoInt", d.efectoInt, 0f, 1f),
            entorno = o.optString("entorno", "").let { if (EfectosExtra.entornoValido(it)) it else "" },
            entornoInt = num(o, "entornoInt", d.entornoInt, 0f, 1f),
            ecualizador = o.optString("ecualizador", "").let { if (EfectosExtra.ecualizadorValido(it)) it else "" },
            limpiaRuido = num(o, "limpiaRuido", d.limpiaRuido, 0f, 1f),
            puerta = num(o, "puerta", d.puerta, 0f, 1f),
            siseo = num(o, "siseo", d.siseo, 0f, 1f),
            igualar = num(o, "igualar", d.igualar, 0f, 1f),
            expresividad = num(o, "expresividad", d.expresividad, 0f, 1.5f),
            variacionRitmo = num(o, "variacionRitmo", d.variacionRitmo, 0f, 2f),
            cantoEscala = o.optString("cantoEscala", d.cantoEscala).let { if (Canto.escalaValida(it)) it else d.cantoEscala },
            cantoMelodia = o.optString("cantoMelodia", d.cantoMelodia).let { if (Canto.melodiaValida(it)) it else d.cantoMelodia },
            cantoAplanar = num(o, "cantoAplanar", d.cantoAplanar, 0f, 1f),
            cantoTranspon = num(o, "cantoTranspon", d.cantoTranspon, -12f, 12f),
            cantoNotaMs = num(o, "cantoNotaMs", d.cantoNotaMs, 80f, 600f),
            cantoPartitura = o.optString("cantoPartitura", "").take(4000),
            cantoBpm = num(o, "cantoBpm", d.cantoBpm, 30f, 240f),
            cantoCorreccionMs = num(o, "cantoCorreccionMs", d.cantoCorreccionMs, 0f, 400f),
            cantoVibrato = num(o, "cantoVibrato", d.cantoVibrato, 0f, 150f),
            cantoVibratoHz = num(o, "cantoVibratoHz", d.cantoVibratoHz, 2f, 9f),
            cantoVibratoRetrasoMs = num(o, "cantoVibratoRetrasoMs", d.cantoVibratoRetrasoMs, 0f, 1500f),
            cantoRepetir = o.optBoolean("cantoRepetir", d.cantoRepetir),
            cantoRitmo = num(o, "cantoRitmo", d.cantoRitmo, 0f, 1f),
            cantoSilabas = num(o, "cantoSilabas", d.cantoSilabas, 0f, 1f),
            cantoHumanizar = num(o, "cantoHumanizar", d.cantoHumanizar, 0f, 1f)
        )
    }
}
