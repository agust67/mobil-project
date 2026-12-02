package cat.casa.llancador

import android.content.Context
import android.telephony.PhoneNumberUtils
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Un contacte que el nen ha proposat i que els pares encara no han autoritzat.
 * [denegatDes]: quan el mòbil ha vist que l'han denegat (null si encara està pendent).
 */
data class ContactePendent(
    val nom: String,
    val telefon: String,
    val enviat: Long,
    val denegatDes: Long? = null
) {
    val denegat: Boolean get() = denegatDes != null
}

/**
 * Peticions de contactes nous.
 *
 * El nen proposa un nom i un número; s'envia a HA (webhook), que ho notifica
 * als pares amb els botons Família / Amic / Denegar. Si l'autoritzen, HA l'afegeix
 * a la llista i arriba al mòbil amb la configuració.
 *
 * Mentrestant, el contacte surt com a «pendent». Desapareix quan ja és a la
 * configuració. Si l'han denegat, surt com a «no autoritzat» durant 24 hores i
 * després desapareix. Si no hi responen, desapareix al cap de 7 dies.
 */
object PeticionsContacte {

    /** Com a molt, aquestes peticions alhora (perquè no s'omplin els avisos dels pares). */
    const val MAXIM_PENDENTS = 3

    private const val CADUCITAT_MS = 7L * 24 * 60 * 60 * 1000
    private const val MOSTRAR_DENEGAT_MS = 24L * 60 * 60 * 1000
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

    /**
     * Peticions per mostrar: pendents (que encara no són a la configuració ni han caducat)
     * i denegades de les darreres 24 hores.
     */
    fun pendents(context: Context, config: Configuracio): List<ContactePendent> {
        val ara = System.currentTimeMillis()
        val vigents = llegir(context).mapNotNull { pendent ->
            val jaEsContacte = config.contactes.any { mateix(it.telefon, pendent.telefon) }
            val esDenegat = config.denegats.any { mateix(it, pendent.telefon) }
            when {
                jaEsContacte -> null
                esDenegat -> {
                    val des = pendent.denegatDes ?: ara
                    if (ara - des < MOSTRAR_DENEGAT_MS) pendent.copy(denegatDes = des) else null
                }
                ara - pendent.enviat < CADUCITAT_MS -> pendent.copy(denegatDes = null)
                else -> null
            }
        }
        desar(context, vigents)
        return vigents
    }

    /** Quantes peticions estan realment pendents (sense comptar les denegades). */
    fun quantesPendents(context: Context, config: Configuracio): Int =
        pendents(context, config).count { !it.denegat }

    private fun mateix(a: String, b: String): Boolean = PhoneNumberUtils.areSamePhoneNumber(a, b, PAIS)

    /**
     * Envia la petició a HA. [alAcabar] es crida des d'un fil de fons:
     * true si HA l'ha rebuda (llavors queda com a pendent).
     */
    fun enviar(context: Context, url: String, nom: String, telefon: String, alAcabar: (Boolean) -> Unit) {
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
                    val cos = JSONObject().put("nom", nom).put("telefon", telefon).toString()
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
                    // Si ja hi havia una petició (denegada) del mateix número, la substituïm.
                    val altres = llegir(app).filterNot { mateix(it.telefon, telefon) }
                    desar(app, altres + ContactePendent(nom, telefon, System.currentTimeMillis()))
                }
            }
            alAcabar(ok)
        }
    }

    /** Cert si aquest número ja és un contacte o ja està pendent. */
    fun jaExisteix(context: Context, config: Configuracio, telefon: String): Boolean =
        config.contactes.any { mateix(it.telefon, telefon) } ||
            pendents(context, config).any { !it.denegat && mateix(it.telefon, telefon) }

    /** Cert si els pares ja han denegat aquest número. */
    fun esDenegat(config: Configuracio, telefon: String): Boolean =
        config.denegats.any { mateix(it, telefon) }

    private fun llegir(context: Context): List<ContactePendent> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAU, null)
            ?: return emptyList()
        return try {
            val llista = JSONArray(text)
            (0 until llista.length()).map {
                val o = llista.getJSONObject(it)
                ContactePendent(
                    o.getString("nom"),
                    o.getString("telefon"),
                    o.getLong("enviat"),
                    if (o.has("denegat_des")) o.getLong("denegat_des") else null
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun desar(context: Context, pendents: List<ContactePendent>) {
        val llista = JSONArray()
        pendents.forEach {
            val o = JSONObject().put("nom", it.nom).put("telefon", it.telefon).put("enviat", it.enviat)
            it.denegatDes?.let { des -> o.put("denegat_des", des) }
            llista.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLAU, llista.toString()).apply()
    }
}
