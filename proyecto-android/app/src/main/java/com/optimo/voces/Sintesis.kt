package com.optimo.voces

import java.util.Locale

/**
 * La tubería completa de una voz: trocea el texto, pide cada trozo al motor base (con el ritmo y tono del perfil),
 * le aplica los efectos y entrega el audio listo. La usan igual el servicio del sistema y la prueba del estudio.
 */
object Sintesis {

    /**
     * @param velocidadPeticion ritmo que pide la app que lee (1 = normal); se multiplica por el del perfil.
     * @param tonoPeticion      tono que pide la app que lee (1 = normal).
     * @param salida            recibe (frecuencia de muestreo, muestras); devuelve false para parar.
     * @return true si salió algún audio; false si no se pudo generar nada (y no se canceló).
     */
    fun generar(
        texto: String, loc: Locale, p: Perfil, velocidadPeticion: Float, tonoPeticion: Float,
        cancelado: () -> Boolean, salida: (Int, FloatArray) -> Boolean
    ): Boolean {
        val trozos = AudioUtil.trocear(texto)
        if (trozos.isEmpty()) return true // nada que leer: no es un fallo
        // "tamaño de garganta" acelera el audio al remuestrearlo; el motor base habla más despacio para compensarlo
        val razon = Efectos.razon(p).toFloat()
        val ritmo = p.velocidad * velocidadPeticion / razon
        val tono = p.tono * tonoPeticion
        val neuronal: Neuronal? = if (p.modelo.isNotEmpty()) (Neuronal.obtener(p.modelo) ?: return false) else null
        val enc = Efectos.Encadenador()
        var fm = 0
        var salio = false
        for (t in trozos) {
            if (cancelado()) return true
            val pcm = (if (neuronal != null) neuronal.sintetizar(t, ritmo, cancelado, p.expresividad, p.variacionRitmo)
                       else Motor.sintetizar(t, loc, p.vozBase, ritmo, tono, cancelado)) ?: continue
            fm = pcm.fm
            val listo = enc.agregar(Efectos.procesar(pcm.datos, pcm.fm, p))
            if (listo.isNotEmpty()) {
                salio = true
                if (!salida(fm, listo)) return true
            }
        }
        if (cancelado()) return true
        val resto = enc.resto()
        if (resto.isNotEmpty() && fm > 0) {
            salio = true
            salida(fm, resto)
        }
        return salio
    }
}
