package com.optimo.voces

/**
 * Una voz = motor base + (opcionalmente) una voz concreta de ese motor + ajustes + cadena de efectos.
 * Cada valor tiene un "neutro" que no cambia nada, así que un perfil recién creado suena como la voz base.
 * Lógica pura (sin Android): se prueba en el ordenador.
 */
class Perfil(
    var id: String = "",
    var nombre: String = "Voz nueva",
    /** Nombre de la voz del motor base (p. ej. "es-es-x-eed-local"). Vacío = la que elija el motor para el idioma. */
    var vozBase: String = "",

    // ---- Ritmo y tono ----
    var velocidad: Float = 1f,      // 0,5..2   ritmo de lectura
    var tono: Float = 1f,           // 0,5..2   tono del motor base (conserva el timbre)
    var tamano: Float = 0f,         // -12..12  semitonos: cambia tono y timbre a la vez ("tamaño de garganta")
    var volumen: Float = 1f,        // 0,2..2

    // ---- Filtros ----
    var pasoAlto: Float = 0f,       // Hz, 0 = apagado (quita graves)
    var pasoBajo: Float = 0f,       // Hz, 0 = apagado (quita agudos)

    // ---- Carácter ----
    var distorsion: Float = 0f,     // 0..1
    var bits: Int = 16,             // 4..16   (16 = apagado)
    var reduccion: Int = 1,         // 1..16   (1 = apagado) baja la frecuencia de muestreo
    var robot: Float = 0f,          // 0..1    mezcla de modulación en anillo
    var robotHz: Float = 60f,       // 20..400
    var coro: Float = 0f,           // 0..1

    // ---- Eco ----
    var ecoMs: Int = 250,           // 50..1000
    var ecoRep: Float = 0f,         // 0..0,9  repeticiones (realimentación)
    var ecoMezcla: Float = 0f,      // 0..1

    // ---- Reverberación ----
    var reverbSala: Float = 0.5f,   // 0..1 tamaño
    var reverbAmort: Float = 0.5f,  // 0..1 amortiguación de agudos
    var reverbMezcla: Float = 0f,   // 0..1

    // ---- Motor ----
    /** Id de un modelo neuronal importado (.onnx de Piper). Vacío = habla el motor base del sistema. */
    var modelo: String = "",

    // ---- Efectos y entornos (1.3.0) ----
    var afinacion: Float = 0f,      // -12..12  semitonos: cambia el tono SIN cambiar la velocidad ni el timbre
    var efecto: String = "",        // id de EfectosExtra.EFECTOS; vacío = ninguno
    var efectoInt: Float = 0.7f,    // 0..1
    var entorno: String = "",       // id de EfectosExtra.ENTORNOS; vacío = ninguno
    var entornoInt: Float = 0.35f,  // 0..1
    var ecualizador: String = "",   // id de EfectosExtra.ECUALIZADORES; vacío = ninguno

    // ---- Limpieza (1.3.0) ----
    var limpiaRuido: Float = 0f,    // 0..1  reducción de ruido de fondo
    var puerta: Float = 0f,         // 0..1  puerta de ruido (silencia los huecos)
    var siseo: Float = 0f,          // 0..1  suaviza las "s" estridentes
    var igualar: Float = 0f,        // 0..1  iguala el volumen entre frases

    // ---- Naturalidad de la voz neuronal (1.4.0) ----
    var expresividad: Float = 0f,   // 0 = la del modelo; 0,3..1,2 = noise_scale de Piper (variación del tono)
    var variacionRitmo: Float = 0f, // 0 = la del modelo; 0,3..1,5 = noise_w de Piper (variación de ritmo y pausas)

    // ---- Canto: ajustes de «Autotune» y «Melodía cantarina» (1.5.1) ----
    var cantoEscala: String = "mayor",     // id de Canto.ESCALAS
    var cantoMelodia: String = "arpegio",  // id de Canto.MELODIAS
    var cantoAplanar: Float = 0.6f,        // 0..1  0 = conserva la entonación natural, 1 = monótona sobre la nota
    var cantoTranspon: Float = 0f,         // -12..12 semitonos que se suben/bajan las notas objetivo
    var cantoNotaMs: Float = 200f,         // 80..600 ms que dura cada nota de la melodía

    // ---- Modo canto (1.6.0): efecto «cantar» ----
    var cantoPartitura: String = "",       // "60:1 62:0.5 ..." (nota MIDI : pulsos); vacío = una melodía por defecto
    var cantoBpm: Float = 100f,            // 30..240 pulsos por minuto
    var cantoCorreccionMs: Float = 40f,    // 0..400 ms que tarda en llegar a cada nota (0 = autotune duro)
    var cantoVibrato: Float = 30f,         // 0..150 cents de profundidad
    var cantoVibratoHz: Float = 5.5f,      // 2..9 oscilaciones por segundo
    var cantoVibratoRetrasoMs: Float = 250f, // 0..1500 ms hasta que empieza el vibrato en cada nota
    var cantoRepetir: Boolean = true,      // repetir la melodía si hay más sílabas que notas
    var cantoRitmo: Float = 1f,            // 0..1 cuánto se ajusta la duración de las sílabas a la partitura
    var cantoSilabas: Float = 0.5f,        // 0..1 sensibilidad para separar sílabas
    var cantoHumanizar: Float = 0.5f       // 0..1 variaciones naturales del tono (Autotune, Melodía y Modo canto)
) {
    fun copia(): Perfil = Perfil(
        id, nombre, vozBase, velocidad, tono, tamano, volumen, pasoAlto, pasoBajo, distorsion, bits, reduccion,
        robot, robotHz, coro, ecoMs, ecoRep, ecoMezcla, reverbSala, reverbAmort, reverbMezcla, modelo,
        afinacion, efecto, efectoInt, entorno, entornoInt, ecualizador, limpiaRuido, puerta, siseo, igualar, expresividad, variacionRitmo,
        cantoEscala, cantoMelodia, cantoAplanar, cantoTranspon, cantoNotaMs,
        cantoPartitura, cantoBpm, cantoCorreccionMs, cantoVibrato, cantoVibratoHz, cantoVibratoRetrasoMs, cantoRepetir, cantoRitmo, cantoSilabas, cantoHumanizar
    )

    /** true si ningún efecto de audio está activo (solo cambia lo que hace el motor base). */
    fun sinEfectos(): Boolean =
        Math.abs(tamano) < 0.01f && pasoAlto <= 0f && pasoBajo <= 0f && distorsion < 0.01f && bits >= 16 &&
            reduccion <= 1 && robot < 0.01f && coro < 0.01f && (ecoMezcla < 0.01f || ecoRep < 0.01f) &&
            reverbMezcla < 0.01f && Math.abs(volumen - 1f) < 0.01f &&
            Math.abs(afinacion) < 0.05f && (efecto.isEmpty() || efectoInt < 0.01f) && (entorno.isEmpty() || entornoInt < 0.01f) &&
            ecualizador.isEmpty() && limpiaRuido < 0.01f && puerta < 0.01f && siseo < 0.01f && igualar < 0.01f
}
