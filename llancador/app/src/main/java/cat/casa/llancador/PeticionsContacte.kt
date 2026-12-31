package cat.casa.llancador

import android.content.Context
import android.telephony.PhoneNumberUtils
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Un contacte que el nen ha proposat i que els pares encara no han autoritzat. */
data class ContactePendent(val nom: String, val telefon: String, val enviat: Long)

/**
 * Peticions de contactes nous.
 *
 * El nen proposa un nom, un número i qui és aquesta persona; s'envia a HA (webhook), que ho notifica
 * als pares amb els botons Propera / Família / Amic / Denegar. Si l'autoritzen, HA l'afegeix
 * a la llista i arriba al mòbil amb la configuració.
 *
 * Mentrestant, el contacte surt com a «pendent». Desapareix quan ja és a la
 * configuració, o al cap de 24 hores (si l'han denegat o no hi han respost).
 */
object PeticionsContacte {

    /** Com a molt, aquestes peticions alhora (perquè no s'omplin els avisos dels pares). */
    const val MAXIM_PENDENTS = 3

    /** Lletres de «Qui és?»: a HA tota la petició ha de cabre en un text de 100. */
    const val MAXIM_DESCRIPCIO = 55

    private const val CADUCITAT_MS = 24L * 60 * 60 * 1000
    private const val TEMPS_ESPERA_MS = 10_000
    private const val PREFS = "peticions_contacte"
    private const val CLAU = "pendents"
    private const val PAIS = "es"

    /**
     * Deixa el número en format de 9 xifres (sense +34 ni 0034).
     * De moment només s'accepten números d'aquí (comencen per 6, 7, 8 o 9).
     * Torna null si no és vàlid.
     */
    fun netejarNumero(text: String): String? {
        val net = text.trim()
            .replace(Regex("[\\s.()-]"), "")
            .replace(Regex("^(\\+|00)34"), "")
        return if (Regex("^[6-9][0-9]{8}$").matches(net)) net else null
    }

    /** Pendents que encara no són a la configuració i no han caducat. */
    fun pendents(context: Context, config: Configuracio): List<ContactePendent> {
        val ara = System.currentTimeMillis()
        val vigents = llegir(context).filter { pendent ->
            ara - pendent.enviat < CADUCITAT_MS &&
                config.contactes.none { PhoneNumberUtils.areSamePhoneNumber(it.telefon, pendent.telefon, PAIS) }
        }
        desar(context, vigents)
        return vigents
    }

    /**
     * Envia la petició a HA. [alAcabar] es crida des d'un fil de fons:
     * true si HA l'ha rebuda (llavors queda com a pendent).
     */
    fun enviar(
        context: Context,
        url: String,
        nom: String,
        telefon: String,
        descripcio: String,
        alAcabar: (Boolean) -> Unit
    ) {
        val app = context.applicationContext
        thread(name = "peticio-contacte") {
            val ok = try {
                val connexio = URL(url).openConnection() as HttpURLConnection
                try {
                    connexio.connectTimeout = TEMPS_ESPERA_MS
                    connexio.readTimeout = TEMPS_ESPERA_MS
                    connexio.requestMethod = "POST"
                    connexio.doOutput = true
                    connexio.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val cos = JSONObject()
                        .put("nom", nom)
                        .put("telefon", telefon)
                        .put("descripcio", descripcio)
                        .toString()
                    connexio.outputStream.use { it.write(cos.toByteArray(Charsets.UTF_8)) }
                    connexio.responseCode in 200..299
                } finally {
                    connexio.disconnect()
                }
            } catch (e: Exception) {
                false
            }
            if (ok) {
                synchronized(this) {
                    desar(app, llegir(app) + ContactePendent(nom, telefon, System.currentTimeMillis()))
                }
            }
            alAcabar(ok)
        }
    }

    /** Cert si aquest número ja és un contacte o ja està pendent. */
    fun jaExisteix(context: Context, config: Configuracio, telefon: String): Boolean =
        config.contactes.any { PhoneNumberUtils.areSamePhoneNumber(it.telefon, telefon, PAIS) } ||
            pendents(context, config).any { PhoneNumberUtils.areSamePhoneNumber(it.telefon, telefon, PAIS) }

    private fun llegir(context: Context): List<ContactePendent> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAU, null)
            ?: return emptyList()
        return try {
            val llista = JSONArray(text)
            (0 until llista.length()).map {
                val o = llista.getJSONObject(it)
                ContactePendent(o.getString("nom"), o.getString("telefon"), o.getLong("enviat"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun desar(context: Context, pendents: List<ContactePendent>) {
        val llista = JSONArray()
        pendents.forEach {
            llista.put(JSONObject().put("nom", it.nom).put("telefon", it.telefon).put("enviat", it.enviat))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLAU, llista.toString()).apply()
    }
}
