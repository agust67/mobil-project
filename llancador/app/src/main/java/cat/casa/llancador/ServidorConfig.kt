package cat.casa.llancador

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/**
 * Baixa la configuració del servidor de casa (LXC 108 «gestio») i en guarda una còpia.
 *
 * - Es prova en arrencar l'inici i, després, com a molt cada 15 minuts
 *   (cada minut si l'últim intent ha fallat).
 * - Només es guarda si el fitxer és un JSON que el llançador entén.
 *   Si el servidor no respon o envia un fitxer dolent, es continua amb la còpia anterior.
 */
object ServidorConfig {

    /** Adreça del fitxer al homelab. Per Tailscale també arriba aquí (subnet router). */
    const val URL_CONFIG = "http://192.168.1.26/configuracio.json"

    private const val CADA_MS = 15 * 60 * 1000L

    /** Si l'últim intent ha fallat (p. ex. la xarxa encara no estava a punt), es torna a provar abans. */
    private const val REINTENT_MS = 60 * 1000L
    private const val TEMPS_ESPERA_MS = 10_000

    /** Nom de la còpia local, dins de la carpeta privada de l'app. */
    const val FITXER_COPIA = "configuracio.json"

    private const val PREFS = "servidor_config"
    private const val CLAU_DARRER_INTENT = "darrer_intent"
    private const val CLAU_DARRERA_BAIXADA = "darrera_baixada"
    private const val CLAU_DARRER_ERROR = "darrer_error"

    @Volatile
    private var baixant = false

    fun fitxerCopia(context: Context): File = File(context.filesDir, FITXER_COPIA)

    /**
     * Baixa la configuració si fa 15 minuts o més de l'últim intent (o sempre, si [forcar]).
     * [alAcabar] es crida sempre, amb true si la configuració ha canviat (des d'un fil de fons
     * si s'ha baixat; si no tocava baixar-la, des del mateix fil que ha cridat).
     */
    fun actualitzarSiCal(context: Context, forcar: Boolean = false, alAcabar: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ara = System.currentTimeMillis()
        val darrerIntent = prefs.getLong(CLAU_DARRER_INTENT, 0L)
        if (baixant) {
            alAcabar(false)
            return
        }
        val espera = if (prefs.contains(CLAU_DARRER_ERROR)) REINTENT_MS else CADA_MS
        if (!forcar && ara - darrerIntent < espera) {
            alAcabar(false)
            return
        }

        baixant = true
        prefs.edit().putLong(CLAU_DARRER_INTENT, ara).apply()
        thread(name = "baixar-config") {
            var canviat = false
            try {
                val text = baixar()
                Configuracio.desdeJson(text) // si no s'entén, salta una excepció i no es guarda
                val copia = fitxerCopia(app)
                val anterior = if (copia.exists()) copia.readText() else null
                if (anterior != text) {
                    val temporal = File(app.filesDir, "$FITXER_COPIA.nou")
                    temporal.writeText(text)
                    temporal.renameTo(copia)
                    canviat = true
                }
                prefs.edit()
                    .putLong(CLAU_DARRERA_BAIXADA, System.currentTimeMillis())
                    .remove(CLAU_DARRER_ERROR)
                    .apply()
            } catch (e: Exception) {
                prefs.edit().putString(CLAU_DARRER_ERROR, e.javaClass.simpleName).apply()
            } finally {
                baixant = false
                alAcabar(canviat)
            }
        }
    }

    private fun baixar(): String {
        val connexio = URL(URL_CONFIG).openConnection() as HttpURLConnection
        try {
            connexio.connectTimeout = TEMPS_ESPERA_MS
            connexio.readTimeout = TEMPS_ESPERA_MS
            connexio.useCaches = false
            val codi = connexio.responseCode
            if (codi != HttpURLConnection.HTTP_OK) error("HTTP $codi")
            return connexio.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connexio.disconnect()
        }
    }

    /** Text curt per a la línia de proves: d'on ve la configuració i quan es va baixar. */
    fun estat(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val baixada = prefs.getLong(CLAU_DARRERA_BAIXADA, 0L)
        val error = prefs.getString(CLAU_DARRER_ERROR, null)
        val origen = when {
            baixada > 0 -> "config servidor " + hora(baixada)
            fitxerCopia(context).exists() -> "config còpia"
            else -> "config de l'app"
        }
        return if (error != null) "$origen (error: $error)" else origen
    }

    private fun hora(milisegons: Long): String =
        DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(milisegons))
}
