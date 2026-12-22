# Optimo Voces 1.6.0

Motor de texto a voz del sistema + estudio para crear voces. Paquete `com.optimo.voces`. Compila con Fusion (misma
combinación que Optimo: AGP 8.5.0, Kotlin 1.9.24, JDK 17, compileSdk 34, minSdk 26; única dependencia: androidx.webkit).

## Qué hace
- **Motor de voz del sistema** (`ServicioVoz`): aparece en Ajustes > Salida de texto a voz. El modo lectura de Optimo (y
  cualquier app que lea en voz alta) lo usa sin tocar nada de Optimo.
- **Voces = motor base + perfil**: pide el habla a otro motor instalado (Voz de Google...) con `synthesizeToFile` y le
  aplica el perfil: velocidad, tono, "tamaño de garganta", filtros, distorsión, bits, robot, coro, eco, reverb.
- **Estudio** (`assets/estudio/index.html`, en un WebView): crear/editar/mezclar/aleatorizar voces, probarlas, grabar el
  dataset de tu voz y exportarlo en ZIP (LJSpeech/Piper), enlaces a Colab/Kaggle (en Optimo si está instalado).
  El HTML también se puede abrir suelto en un navegador (usa un puente de mentira) para editarlo en Fusion.

## Novedades 1.6.1
- **Voz menos metálica en autotune, melodía y canto**: la normalización del PSOLA se suaviza (antes variaba hasta 7× al bajar el tono), se iguala el volumen al original, las marcas de tono se alinean por correlación y se usa una ventana más ancha al bajar el tono.
- Nuevo ajuste **Humanizar** (deriva lenta, vibración leve y marcas aleatorias): sube si suena a robot.
- **Editor rediseñado**: los ajustes están en secciones plegables (toca el título para desplegar), cada una con «Restablecer esta sección». La barra con el texto de prueba y **▶ Probar** queda fija abajo.
- Modo canto: «Subir o bajar las notas» ya es accesible.

## Descripciones
Cada control del editor lleva una descripción corta de qué hace (`DESC` en `index.html`).

## Efectos, lugares y altavoces (nuevo en 1.3.0)
`EfectosExtra.kt` (Kotlin puro, escrito desde cero; el catálogo se inspira en el de Tsubaki/SmartStack, sin copiar su código GPL):
- **Afinación** ±12 semitonos sin cambiar la velocidad (WSOLA + remuestreo).
- **Efectos de carácter** (uno por voz, con intensidad): teléfono, línea digital µ-law/A-law, radio táctica, radio FM, cinta de casete,
  flanger, armonizador (acorde), robot espectral, fallo digital.
- **Lugares** (23, con cola de reverberación): habitación, catedral, cueva, bajo el agua, voz interior...
- **Altavoz** (8 ecualizadores): reloj, móvil, auriculares, Bluetooth, cine en casa, coche, telefonía.
- Pestaña Voces > «Plantillas con efectos y lugares»: 14 voces de ejemplo que se añaden con un toque.
- **Limpieza** (`Limpieza.kt`, se aplica antes que nada): reducir ruido de fondo (resta espectral), puerta de ruido, suavizar «s» estridentes e igualar volumen entre frases. Plantilla «Voz limpia».
- **Canto** (1.5.0, `Canto.kt`): efectos *Autotune* (lleva el tono a las notas de una escala), *Melodía cantarina* (la voz «canta» una melodía que cambia de nota en cada sílaba; PSOLA, no cambia la duración) y *Susurro*. Ajustes (1.5.1): escala (6), melodía (5), «aplanar la entonación», subir/bajar notas y duración de cada nota. Plantillas de estilo: Cantarín, Karaoke, Susurro, Voz grave, Locutor, Radio antigua.
- **Modo canto** (1.6.0, efecto «Modo canto (partitura)»): una nota por sílaba (detectada en el audio), vocales alargadas al ritmo de la partitura, corrección de tono con deslizamiento, vibrato con retraso, tempo y repetición. La partitura se arma tocando notas (Do..Si, octava, duración en pulsos) o cargando una melodía hecha (Cumpleaños feliz, Hermano Jacques, Oda a la alegría, escala, arpegio). La melodía se lleva sola a la octava de la voz. Se procesa por frase.
- **Naturalidad** (1.4.0, voces neuronales): «Expresividad del tono» (noise_scale) y «Variación del ritmo y las pausas» (noise_w) de Piper, por voz; 0 = el valor del modelo.
- Clonación de voz: es la app aparte ClonaVoz.

## Motor neuronal (nuevo en 1.2.0)
- Ejecuta modelos de Piper (`.onnx` + `.onnx.json`) con ONNX Runtime (solo arm64-v8a). Se importan desde la pestaña «Entrenar»
  y se eligen en el editor de una voz («Motor de voz»); los efectos y la velocidad siguen funcionando encima.
- `Fonemas.kt`: texto español -> fonemas IPA por reglas (con números y símbolos a palabras). El dataset exportado lleva
  `metadata_fonemas.csv` con esos mismos fonemas; el cuaderno entrena con `--data.phoneme_type text`, así entrenamiento y móvil
  coinciden. Los ids de entrada siguen el esquema de Piper: BOS, (fonema, PAD)*, EOS.
- Sin probar en un móvil real todavía: el entrenamiento, la importación y la voz neuronal son lo primero a verificar.

## Estructura
- `Perfil, Wav, Efectos, EfectosExtra, Canto, Limpieza, AudioUtil, Dataset, Fonemas`: lógica pura (sin Android), probada en el ordenador.
- `Motor, Neuronal, Modelos, Sintesis, ServicioVoz, ActividadesTts`: motores de voz. `Grabador, Reproductor`: audio.
- `Puente, MainActivity`: WebView + puente JS (solo contenido propio, enlaces externos fuera).
- `assets/frases/es.txt`: ~1050 frases para grabar (editable; las 121 primeras no han cambiado, así que las grabaciones antiguas siguen valiendo).

## Entrenamiento
`colab/entrenar_voz_piper.ipynb`: cuaderno de Colab para el ajuste fino con Piper (piper1-gpl, `piper_tts.train`), hecho a partir de su guía TRAINING.md. Se abre desde la app con una URL de Colab->GitHub (constante `CUADERNO` en `assets/estudio/index.html`; asume el repo c4rp3di/fusion-optimo-voces, ruta proyecto-android/colab/). Sin probar de punta a punta.
