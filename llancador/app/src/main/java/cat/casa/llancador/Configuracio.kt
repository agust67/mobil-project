package cat.casa.llancador

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Una app del mòbil permesa des de casa (a més de les integrades del Llançador).
 * Si porta [apk] i no està instal·lada, el Llançador la baixa i la instal·la sol;
 * [sha256] serveix per comprovar que el fitxer és el bo.
 */
data class AppExtra(
    val paquet: String,
    val nom: String,
    val apk: String? = null,
    val sha256: String? = null,
    /** Fals per a apps que han d'estar instal·lades però sense casella a l'inici (p. ex. Tailscale). */
    val casella: Boolean = true
)

/** VPN obligatòria del mòbil: l'app (Tailscale) i l'exit node per on ha de sortir tot. */
data class Vpn(val paquet: String, val exitNode: String?)

/** Franja del navegador d'un tipus de dia: de [inici] a [fi], com a molt [minuts] en total. */
data class FranjaNavegador(val inici: LocalTime, val fi: LocalTime, val minuts: Int)

/**
 * Navegador amb horari: l'app [paquet] només es pot obrir dins la franja del dia
 * (feiners o cap de setmana) i fins que s'acaben els minuts del dia.
 * Si una franja és null, aquell tipus de dia no es pot navegar.
 */
data class Navegador(val paquet: String, val feiners: FranjaNavegador?, val capDeSetmana: FranjaNavegador?)

/** Temps de joc: les [apps] (paquets) comparteixen uns minuts al dia, en total (0 = gens). */
data class TempsJoc(val apps: Set<String>, val minutsFeiners: Int, val minutsCapDeSetmana: Int)

/** Un contacte al qual el nen pot trucar. El grup (propera, familia, amics) serveix per als modes. */
data class Contacte(val nom: String, val telefon: String, val grup: String = "familia")

/**
 * Configuració del llançador.
 *
 * Primer es llegeix la còpia baixada del servidor de casa (vegeu [ServidorConfig]).
 * Si encara no n'hi ha cap, es fa servir `assets/configuracio.json`, que va dins de l'app.
 */
data class Configuracio(
    val contactes: List<Contacte>,
    /** Apps que surten a l'inici, per ordre: telefon, llanterna, rellotge, calculadora, camera, com_funciona, fons. */
    val apps: List<String>,
    /** Modes amb horari (nit, escola). */
    val modes: List<Mode> = emptyList(),
    /** Adreça on s'envien les peticions de contactes nous (webhook de HA), o null si no n'hi ha. */
    val peticionsUrl: String? = null,
    /** Altres apps permeses (per nom de paquet), triades des de HA. */
    val appsExtra: List<AppExtra> = emptyList(),
    /** VPN obligatòria, o null si encara no n'hi ha. */
    val vpn: Vpn? = null,
    /** Navegador amb horari i límit de temps, o null si no n'hi ha. */
    val navegador: Navegador? = null,
    /** Fons de pantalla aprovats que el nen pot triar (adreces d'imatges del servidor de casa). */
    val fons: List<String> = emptyList(),
    /** Límit diari de temps de joc, o null si no n'hi ha. */
    val joc: TempsJoc? = null,
    /**
     * Barra fixa de baix de l'inici (com el Dock de l'iPhone), triada des de HA: fins a 4 apps,
     * cadascuna amb la clau d'una app integrada (telefon, camera, com_funciona…) o el paquet
     * d'una app permesa. Null si el servidor no ho diu: llavors el Llançador en posa unes per defecte.
     */
    val barra: List<String>? = null
) {

    companion object {
        private const val FITXER = "configuracio.json"

        /** Apps per defecte si la configuració no en diu res. */
        private val APPS_PER_DEFECTE = listOf("telefon", "llanterna", "com_funciona", "fons")

        /**
         * Llegeix la configuració: la còpia del servidor si n'hi ha, si no la de l'app.
         * Si tot falla, torna una configuració buida.
         */
        fun llegir(context: Context): Configuracio {
            val copia = ServidorConfig.fitxerCopia(context)
            if (copia.exists()) {
                try {
                    return desdeJson(copia.readText())
                } catch (e: Exception) {
                    // Còpia malmesa: continuem amb la de l'app.
                }
            }
            return try {
                val text = context.assets.open(FITXER).bufferedReader().use { it.readText() }
                desdeJson(text)
            } catch (e: Exception) {
                Configuracio(contactes = emptyList(), apps = APPS_PER_DEFECTE)
            }
        }

        /** Converteix el text JSON en una configuració. */
        fun desdeJson(text: String): Configuracio {
            val arrel = JSONObject(text)

            val contactes = buildList {
                val llista = arrel.optJSONArray("contactes")
                if (llista != null) {
                    for (i in 0 until llista.length()) {
                        val element = llista.getJSONObject(i)
                        add(
                            Contacte(
                                nom = element.getString("nom"),
                                telefon = element.getString("telefon"),
                                grup = element.optString("grup", "familia")
                            )
                        )
                    }
                }
            }

            val apps = arrel.optJSONArray("apps")?.let { textos(it) } ?: APPS_PER_DEFECTE

            val peticionsUrl = arrel.optString("peticions_url").takeIf { it.isNotBlank() }

            val appsExtra = buildList {
                val llista = arrel.optJSONArray("apps_extra")
                if (llista != null) {
                    for (i in 0 until llista.length()) {
                        val element = llista.getJSONObject(i)
                        val paquet = element.optString("paquet")
                        if (paquet.isBlank()) continue
                        add(
                            AppExtra(
                                paquet = paquet,
                                nom = element.optString("nom", paquet),
                                apk = element.optString("apk").takeIf { it.isNotBlank() },
                                sha256 = element.optString("sha256").takeIf { it.isNotBlank() },
                                casella = element.optBoolean("casella", true)
                            )
                        )
                    }
                }
            }

            val vpn = arrel.optJSONObject("vpn")?.let { v ->
                val paquet = v.optString("paquet")
                if (paquet.isBlank()) null
                else Vpn(paquet, v.optString("exit_node").takeIf { it.isNotBlank() })
            }

            val navegador = arrel.optJSONObject("navegador")?.let { n ->
                val paquet = n.optString("paquet")
                if (paquet.isBlank()) null
                else Navegador(paquet, franja(n.optJSONObject("feiners")), franja(n.optJSONObject("cap_setmana")))
            }

            val fons = arrel.optJSONArray("fons")?.let { textos(it) }
                ?.filter { it.startsWith("http") } ?: emptyList()

            val modes = arrel.optJSONArray("modes")?.let { llista ->
                (0 until llista.length()).map { mode(llista.getJSONObject(it)) }
            } ?: listOfNotNull(modeNitAntic(arrel))

            val joc = arrel.optJSONObject("joc")?.let { j ->
                TempsJoc(
                    apps = j.optJSONArray("apps")?.let { textos(it).toSet() } ?: emptySet(),
                    minutsFeiners = j.optInt("feiners", 0),
                    minutsCapDeSetmana = j.optInt("cap_setmana", 0)
                )
            }?.takeIf { it.apps.isNotEmpty() }

            val barra = arrel.optJSONArray("barra")?.let { textos(it) }
                ?.filter { it.isNotBlank() }?.distinct()?.take(4)?.takeIf { it.isNotEmpty() }

            return Configuracio(
                contactes = contactes,
                apps = apps,
                modes = modes,
                peticionsUrl = peticionsUrl,
                appsExtra = appsExtra,
                vpn = vpn,
                navegador = navegador,
                fons = fons,
                joc = joc,
                barra = barra
            )
        }

        /**
         * Un mode amb horari. Les franges van per dia: "1" (dilluns) … "7" (diumenge).
         * Un dia sense franja no té mode.
         */
        private fun mode(objecte: JSONObject): Mode {
            val dies = objecte.optJSONObject("franges")
            val franges = DayOfWeek.entries.mapNotNull { dia ->
                dies?.optJSONObject(dia.value.toString())?.let { f ->
                    dia to Franja(LocalTime.parse(f.getString("inici")), LocalTime.parse(f.getString("fi")))
                }
            }.toMap()
            return Mode(
                id = objecte.getString("id"),
                nom = objecte.getString("nom"),
                franges = franges,
                appsBloquejades = objecte.optJSONArray("apps_bloquejades")?.let { textos(it).toSet() } ?: emptySet(),
                grupsPermesos = objecte.optJSONArray("grups_permesos")?.let { textos(it).toSet() } ?: emptySet(),
                senseFins = objecte.optString("sense_fins").takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) }
            )
        }

        /**
         * Mode nit de les configuracions antigues (sense "modes"): el mateix horari cada dia,
         * i bloquejades les apps que no porten "nit": true (o no són a "apps_nit").
         */
        private fun modeNitAntic(arrel: JSONObject): Mode? {
            val nit = arrel.optJSONObject("mode_nit") ?: return null
            val franja = Franja(LocalTime.parse(nit.getString("inici")), LocalTime.parse(nit.getString("fi")))
            val extres = arrel.optJSONArray("apps_extra")
            val bloquejades = buildSet {
                if (extres != null) {
                    for (i in 0 until extres.length()) {
                        val app = extres.getJSONObject(i)
                        if (!app.optBoolean("nit", false)) add(app.optString("paquet"))
                    }
                }
                val deNit = arrel.optJSONArray("apps_nit")?.let { textos(it) }
                    ?: listOf("telefon", "llanterna", "rellotge")
                addAll(listOf("rellotge", "calculadora", "camera").filter { it !in deNit })
            }
            return Mode(
                id = Mode.NIT,
                nom = "Mode nit",
                franges = DayOfWeek.entries.associateWith { franja },
                appsBloquejades = bloquejades,
                grupsPermesos = nit.optJSONArray("grups_permesos")?.let { textos(it).toSet() } ?: setOf("familia")
            )
        }

        /** Una franja del navegador, o null si no n'hi ha o té 0 minuts. */
        private fun franja(objecte: JSONObject?): FranjaNavegador? {
            if (objecte == null) return null
            return try {
                val minuts = objecte.optInt("minuts", 0)
                if (minuts <= 0) null
                else FranjaNavegador(
                    LocalTime.parse(objecte.getString("inici")),
                    LocalTime.parse(objecte.getString("fi")),
                    minuts
                )
            } catch (e: Exception) {
                null
            }
        }

        private fun textos(llista: JSONArray): List<String> =
            (0 until llista.length()).map { llista.getString(it) }
    }
}
