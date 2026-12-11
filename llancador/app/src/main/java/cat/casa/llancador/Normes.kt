package cat.casa.llancador

import android.content.Context
import android.telephony.PhoneNumberUtils
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Normes de qui pot trucar i quan. Les fan servir la pantalla d'inici,
 * la de contactes, el filtre de trucades entrants i el de sortints.
 */
object Normes {

    /** País per comparar números escrits amb o sense +34. */
    private const val PAIS = "es"

    /**
     * Només per a proves: null segueix l'horari; cert força el mode nit;
     * fals força el mode dia.
     */
    var forcarModeNit: Boolean? = null

    /** Cert si ara mateix és l'horari del mode nit. */
    fun modeNitActiu(config: Configuracio, ara: LocalTime = LocalTime.now()): Boolean {
        forcarModeNit?.let { return it }
        val nit = config.modeNit ?: return false
        return if (nit.inici <= nit.fi) {
            ara >= nit.inici && ara < nit.fi
        } else {
            ara >= nit.inici || ara < nit.fi
        }
    }

    /** Apps integrades que sempre es poden fer servir, també de nit. */
    private val INTEGRADES_SEMPRE = setOf("telefon", "llanterna")

    /**
     * Cert si l'app integrada [clau] es pot fer servir de nit. Ho diu HA (apps_nit); si el
     * servidor encara no ho envia, val [perDefecte] (el que porta el Llançador).
     */
    fun integradaDeNit(config: Configuracio, clau: String, perDefecte: Boolean): Boolean =
        clau in INTEGRADES_SEMPRE || config.appsNit?.contains(clau) ?: perDefecte

    /**
     * Quan comença o acaba el proper mode nit (en mil·lisegons), per amagar o tornar a
     * mostrar les apps «només de dia» a l'hora, encara que el nen no torni a l'inici.
     */
    fun properCanviNit(config: Configuracio, ara: LocalDateTime = LocalDateTime.now()): Long? {
        val nit = config.modeNit ?: return null
        val zona = ZoneId.systemDefault()
        return listOf(nit.inici, nit.fi).map { hora ->
            val avui = ara.toLocalDate().atTime(hora)
            if (avui.isAfter(ara)) avui else avui.plusDays(1)
        }.minOrNull()?.atZone(zona)?.toInstant()?.toEpochMilli()
    }

    /** Contactes amb qui es pot parlar ara (al mode nit, només els grups permesos). */
    fun contactesDisponibles(config: Configuracio, ara: LocalTime = LocalTime.now()): List<Contacte> {
        val nit = config.modeNit
        if (!modeNitActiu(config, ara) || nit == null) return config.contactes
        return config.contactes.filter { it.grup in nit.grupsPermesos }
    }

    /** El contacte que té aquest número, si n'hi ha cap. */
    fun contacteDe(config: Configuracio, numero: String): Contacte? =
        config.contactes.firstOrNull { PhoneNumberUtils.areSamePhoneNumber(it.telefon, numero, PAIS) }

    /** Cert si ara mateix es pot parlar amb aquest número (entrant o sortint). */
    fun numeroPermesAra(context: Context, numero: String?): Boolean {
        if (numero.isNullOrBlank()) return false
        val config = Configuracio.llegir(context)
        val contacte = contacteDe(config, numero) ?: return false
        return contacte in contactesDisponibles(config)
    }
}
