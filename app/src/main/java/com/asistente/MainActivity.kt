package com.asistente

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.text.Normalizer
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {
    private lateinit var texto: TextView
    private lateinit var voz: TextToSpeech
    private var modelo: Model? = null
    private var reconocedor: Recognizer? = null
    private var oido: SpeechService? = null
    private var activo = false
    private var esperaHasta = 0L

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        texto = TextView(this).apply {
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            text = "Preparando español..."
        }
        setContentView(texto)
        voz = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) voz.language = Locale("es", "ES") }
        StorageService.unpack(this, "model-es", "model",
            { m -> modelo = m; texto.text = "Di: Roi, y tu orden"; empezar() },
            { e -> texto.text = "Error: ${e.message}" })
        requestPermissions(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS), 1
        )
    }

    private fun empezar() {
        val m = modelo ?: return
        if (!activo || oido != null ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val r = Recognizer(m, 16000f)
            reconocedor = r
            oido = SpeechService(r, 16000f).also { it.startListening(this) }
        } catch (e: Exception) {
            texto.text = "No pude usar el micrófono"
        }
    }

    private fun parar() {
        oido?.stop()
        oido?.shutdown()
        oido = null
        reconocedor?.close()
        reconocedor = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        activo = true
        if (Settings.canDrawOverlays(this)) startForegroundService(Intent(this, Burbuja::class.java))
        if (intent.getBooleanExtra("activar", false)) {
            intent.removeExtra("activar")
            esperaHasta = System.currentTimeMillis() + 10000
            decir("Dime")
        }
        empezar()
    }

    override fun onPause() {
        activo = false
        parar()
        super.onPause()
    }

    override fun onDestroy() {
        parar()
        modelo?.close()
        voz.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<out String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, resultados)
        empezar()
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    override fun onResult(hypothesis: String?) {
        if (!activo || voz.isSpeaking || hypothesis == null) return
        val frase = JSONObject(hypothesis).optString("text")
        if (frase.isBlank()) return
        texto.text = "Oí: $frase"
        procesar(limpiar(frase))
    }

    override fun onPartialResult(hypothesis: String?) {}
    override fun onFinalResult(hypothesis: String?) {}
    override fun onTimeout() {}
    override fun onError(exception: Exception?) {
        texto.text = "Error de voz: ${exception?.message}"
    }

    private fun procesar(f: String) {
        val clave = Regex("\\b(roi|roy|rey)\\b").find(f)
        if (clave != null) {
            val orden = f.substring(clave.range.last + 1).trim()
            if (orden.isEmpty()) {
                esperaHasta = System.currentTimeMillis() + 8000
                decir("Dime")
            } else {
                esperaHasta = 0
                ejecutar(orden)
            }
        } else if (System.currentTimeMillis() < esperaHasta) {
            esperaHasta = 0
            ejecutar(f)
        }
    }

    private fun limpiar(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").trim()

    private fun ejecutar(f: String) {
        when {
            f.startsWith("abre ") -> abrir(f.removePrefix("abre ").trim())
            f.startsWith("llama a ") -> llamar(f.removePrefix("llama a ").trim())
            "siguiente" in f || "cambia la musica" in f || "cambia la cancion" in f ->
                musica(KeyEvent.KEYCODE_MEDIA_NEXT)
            "anterior" in f -> musica(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            "pausa" in f -> musica(KeyEvent.KEYCODE_MEDIA_PAUSE)
            "reproduce" in f || "continua" in f -> musica(KeyEvent.KEYCODE_MEDIA_PLAY)
            else -> decir("No entendí la orden: $f")
        }
    }

    private fun abrir(dicho: String) {
        val nombre = if (dicho in listOf("guasap", "wasap", "guasa", "whats app")) "whatsapp" else dicho
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(i, 0)
            .map { limpiar(it.loadLabel(packageManager).toString()) to it.activityInfo.packageName }
        val app = apps.firstOrNull { it.first == nombre } ?: apps.firstOrNull { nombre in it.first }
        val abrirApp = app?.let { packageManager.getLaunchIntentForPackage(it.second) }
        if (abrirApp == null) return decir("No encontré la aplicación $nombre")
        decir("Abriendo $nombre")
        startActivity(abrirApp)
    }

    private fun llamar(nombre: String) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED
        ) return decir("Necesito permiso de contactos y teléfono")

        val lista = mutableListOf<Pair<String, String>>()
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) {
                val n = it.getString(0) ?: continue
                val t = it.getString(1) ?: continue
                lista.add(limpiar(n) to t)
            }
        }
        val exactos = lista.filter { it.first == nombre }
        val posibles = exactos.ifEmpty { lista.filter { nombre in it.first } }
        val nombres = posibles.map { it.first }.distinct()
        when {
            nombres.isEmpty() -> decir("No encontré a $nombre")
            nombres.size > 1 -> decir("Hay varios: ${nombres.take(3).joinToString()}. Di el nombre completo")
            else -> {
                decir("Llamando a ${nombres[0]}")
                startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", posibles[0].second, null)))
            }
        }
    }

    private fun musica(tecla: Int) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
        texto.text = "Listo"
    }

    private fun decir(mensaje: String) {
        texto.text = mensaje
        voz.speak(mensaje, TextToSpeech.QUEUE_FLUSH, null, "m")
    }
}
