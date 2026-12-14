# Optimo Voces 1.0.1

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

## Pendiente (siguiente versión)
- Motor neuronal en el móvil (ONNX Runtime + fonemizador) para hablar con el modelo `.onnx` entrenado en Colab.
- Cuaderno de entrenamiento de Piper (no incluido: hay que comprobarlo contra la guía actual de Piper).

## Estructura
- `Perfil, Wav, Efectos, AudioUtil, Dataset`: lógica pura (sin Android), probada en el ordenador.
- `Motor, Sintesis, ServicioVoz, ActividadesTts`: motor del sistema. `Grabador, Reproductor`: audio.
- `Puente, MainActivity`: WebView + puente JS (solo contenido propio, enlaces externos fuera).
- `assets/frases/es.txt`: frases para grabar (editable).
