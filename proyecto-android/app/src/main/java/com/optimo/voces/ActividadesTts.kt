package com.optimo.voces

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

/** Android pregunta a cada motor de voz qué voces tiene (CHECK_TTS_DATA). Respondemos y cerramos sin mostrar nada. */
class ComprobarDatosVoz : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val res = Intent()
        res.putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, arrayListOf("spa-ESP", "spa-MEX", "eng-USA"))
        res.putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, ArrayList<String>())
        setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, res)
        finish()
    }
}

/** "Escuchar un ejemplo" en los ajustes de voz del sistema: devolvemos una frase de muestra en el idioma pedido. */
class MuestraTexto : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val idioma = intent?.getStringExtra("language") ?: "spa"
        val frase = if (idioma.startsWith("en")) "Hello, this is a sample of my voice."
        else "Hola, esta es una muestra de mi voz."
        val res = Intent()
        res.putExtra("sampleText", frase)
        setResult(TextToSpeech.LANG_AVAILABLE, res)
        finish()
    }
}
