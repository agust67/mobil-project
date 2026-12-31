package cat.casa.llancador

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Franja d'un dia: de [inici] a [fi]. Si [fi] és més d'hora que [inici], acaba l'endemà. */
data class Franja(val inici: LocalTime, val fi: LocalTime)

/**
 * Un mode amb horari (mode nit, mode escola): mentre és actiu, bloqueja unes apps i només
 * deixa parlar amb uns grups de contactes. Cada dia de la setmana pot tenir la seva franja
 * (o cap). Tot es tria des de HA.
 */
data class Mode(
    val id: String,
    val nom: String,
    val franges: Map<DayOfWeek, Franja>,
    /** Apps bloquejades: clau d'una app integrada (rellotge, camera…) o paquet de les altres. */
    val appsBloquejades: Set<String>,
    /** Grups de contactes amb qui es pot parlar mentre és actiu. */
    val grupsPermesos: Set<String>,
    /** Fins a aquest dia (inclòs) el mode no s'activa: festius i vacances. */
    val senseFins: LocalDate? = null
) {

    /**
     * Quan comença i acaba el mode del dia [dia], o null si aquell dia no n'hi ha.
     * La nit de divendres és la que comença divendres al vespre: si l'inici és de matinada
     * (p. ex. 00:30), vol dir la matinada de l'endemà.
     */
    fun periode(dia: LocalDate): Pair<LocalDateTime, LocalDateTime>? {
        if (senseFins != null && !dia.isAfter(senseFins)) return null
        val franja = franges[dia.dayOfWeek] ?: return null
        if (franja.inici == franja.fi) return null
        val diaInici = if (id == NIT && franja.inici < LocalTime.NOON) dia.plusDays(1) else dia
        val diaFi = if (franja.fi > franja.inici) diaInici else diaInici.plusDays(1)
        return diaInici.atTime(franja.inici) to diaFi.atTime(franja.fi)
    }

    /** Quan s'acaba, si ara mateix és actiu; si no ho és, null. */
    fun fiSiActiu(ara: LocalDateTime): LocalDateTime? =
        (-1L..0L).mapNotNull { periode(ara.toLocalDate().plusDays(it)) }
            .firstOrNull { (inici, fi) -> ara >= inici && ara < fi }
            ?.second

    /** Proper moment en què comença o acaba, o null si no n'hi ha cap a la vista. */
    fun properCanvi(ara: LocalDateTime): LocalDateTime? =
        (-1L..7L).mapNotNull { periode(ara.toLocalDate().plusDays(it)) }
            .flatMap { listOf(it.first, it.second) }
            .filter { it > ara }
            .minOrNull()

    companion object {
        const val NIT = "nit"
        const val ESCOLA = "escola"
    }
}
