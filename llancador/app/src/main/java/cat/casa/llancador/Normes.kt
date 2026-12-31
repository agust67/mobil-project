package cat.casa.llancador

import android.content.Context
import android.telephony.PhoneNumberUtils
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Normes de qui pot trucar i quines apps es poden fer servir segons l'hora (mode nit i mode
 * escola). Les fan servir la pantalla d'inici, la de contactes, el filtre de trucades
 * entrants i el de sortints.
 */
object Normes {

    /** País per comparar números escrits amb o sense +34. */
    private const val PAIS = "es"

    /** Valor de [forcat] que vol dir «cap mode». */
    const val CAP_MODE = "cap"

    /**
     * Només per a proves: null segueix l'horari; l'id d'un mode ([Mode.NIT], [Mode.ESCOLA])
     * el força; [CAP_MODE] els apaga tots.
     */
    @Volatile
    var forcat: String? = null

    /** Apps que cap mode pot bloquejar. La llanterna, «Fons» i «Com funciona» es trien des de HA, com les altres. */
    private val MAI_BLOQUEJADES = setOf("telefon")

    /** Modes actius ara mateix (n'hi pot haver més d'un si els horaris se solapen). */
    fun modesActius(config: Configuracio, ara: LocalDateTime = LocalDateTime.now()): List<Mode> =
        when (val mode = forcat) {
            null -> config.modes.filter { it.fiSiActiu(ara) != null }
            CAP_MODE -> emptyList()
            else -> config.modes.filter { it.id == mode }
        }

    /** Cert si algun mode actiu bloqueja aquesta app (clau d'una app integrada o paquet). */
    fun appBloquejada(config: Configuracio, clau: String, ara: LocalDateTime = LocalDateTime.now()): Boolean =
        clau !in MAI_BLOQUEJADES && modesActius(config, ara).any { clau in it.appsBloquejades }

    /**
     * Quan comença o acaba el proper mode (en mil·lisegons), per amagar o tornar a mostrar
     * les apps a l'hora, encara que el nen no torni a l'inici.
     */
    fun properCanviMode(config: Configuracio, ara: LocalDateTime = LocalDateTime.now()): Long? =
        config.modes.mapNotNull { it.properCanvi(ara) }.minOrNull()
            ?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()

    /** Contactes amb qui es pot parlar ara (en un mode, només els grups que permet). */
    fun contactesDisponibles(config: Configuracio, ara: LocalDateTime = LocalDateTime.now()): List<Contacte> {
        val actius = modesActius(config, ara)
        return config.contactes.filter { contacte -> actius.all { contacte.grup in it.grupsPermesos } }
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
