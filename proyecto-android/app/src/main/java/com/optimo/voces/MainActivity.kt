package com.optimo.voces

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject

/** Pantalla única: el estudio (assets/estudio/index.html) dentro de un WebView, servido desde https://appassets.androidplatform.net. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var puente: Puente? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Almacen.iniciar(applicationContext)
        Motor.asegurar(applicationContext)

        window.statusBarColor = Color.parseColor("#14121F")
        window.navigationBarColor = Color.parseColor("#14121F")

        val w = WebView(this)
        web = w
        w.setBackgroundColor(Color.parseColor("#14121F"))
        setContentView(w)

        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true)

        val cargador = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val u = request?.url ?: return null
                return cargador.shouldInterceptRequest(u)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url ?: return true
                if (u.host == "appassets.androidplatform.net") return false
                if (u.scheme == "https") abrirUrl(u.toString(), false) // nada externo se carga dentro del estudio
                return true
            }
        }

        val p = Puente(this, w)
        puente = p
        w.addJavascriptInterface(p, "Voces")
        w.loadUrl("https://appassets.androidplatform.net/assets/estudio/index.html")
    }

    // ------------------------------------------------------------------ micrófono

    fun tienePermisoMic(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun pedirPermisoMic() {
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), PEDIR_MIC)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PEDIR_MIC) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            puente?.emitir("permiso", JSONObject().put("ok", ok))
        }
    }

    // ------------------------------------------------------------------ exportar el dataset

    fun pedirDestinoZip() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "application/zip"
        i.putExtra(Intent.EXTRA_TITLE, "mi-voz-dataset.zip")
        try {
            startActivityForResult(i, CREAR_ZIP)
        } catch (e: ActivityNotFoundException) {
            puente?.emitir("exportado", JSONObject().put("ok", false).put("msg", "Este móvil no tiene selector de archivos."))
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ELEGIR_MODELO) {
            val uris = ArrayList<Uri>()
            val clip = data?.clipData
            if (resultCode == RESULT_OK && clip != null) {
                for (k in 0 until clip.itemCount) uris.add(clip.getItemAt(k).uri)
            } else if (resultCode == RESULT_OK && data?.data != null) {
                uris.add(data.data!!)
            }
            if (uris.isEmpty()) puente?.emitir("modeloImportado", JSONObject().put("ok", false).put("msg", "Cancelado."))
            else puente?.copiarModelos(uris)
            return
        }
        if (requestCode == CREAR_ZIP) {
            val uri: Uri? = data?.data
            if (resultCode == RESULT_OK && uri != null) puente?.escribirZip(uri)
            else puente?.emitir("exportado", JSONObject().put("ok", false).put("msg", "Cancelado."))
        }
    }

    // ------------------------------------------------------------------ importar un modelo

    fun pedirModelos() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(i, ELEGIR_MODELO)
        } catch (e: ActivityNotFoundException) {
            puente?.emitir("modeloImportado", JSONObject().put("ok", false).put("msg", "Este móvil no tiene selector de archivos."))
        }
    }

    // ------------------------------------------------------------------ salidas

    /** Abre una dirección https fuera de la app: en Optimo si se pide y está instalado, y si no en el navegador por defecto. */
    fun abrirUrl(url: String, enOptimo: Boolean) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (enOptimo) {
            try {
                startActivity(Intent(i).setPackage("com.optimo.navegador"))
                return
            } catch (e: ActivityNotFoundException) { /* no está instalado: navegador por defecto */ }
        }
        try { startActivity(i) } catch (e: ActivityNotFoundException) { }
    }

    fun abrirAjustesVoz() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e2: Exception) { }
        }
    }

    // ------------------------------------------------------------------ atrás y cierre

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // el estudio decide si "atrás" cierra una hoja o cambia de pestaña; si no, se sale
        web.evaluateJavascript("(window.atras&&window.atras())?1:0") { r ->
            if (r != "1") finish()
        }
    }

    override fun onDestroy() {
        puente?.cerrar()
        web.removeJavascriptInterface("Voces")
        web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val PEDIR_MIC = 11
        private const val CREAR_ZIP = 12
        private const val ELEGIR_MODELO = 13
    }
}
