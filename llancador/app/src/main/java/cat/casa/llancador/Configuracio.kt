package cat.casa.llancador

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

/**
 * Una app del mòbil permesa des de casa (a més de les integrades del Llançador).
 * Si porta [apk] i no està instal·lada, el Llançador la baixa i la instal·la sol;
 * [sha256] serveix per comprovar que el fitxer és el bo.
 */
data class AppExtra(
    val paquet: String,
    val nom: String,
    val deNit: Boolean = false,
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

/** Un contacte al qual el nen pot trucar. El grup serveix per al mode nit. */
data class Contacte(val nom: String, val telefon: String, val grup: String = "familia")

/**
 * Horari del mode nit. Si l'inici és més tard que la fi (21:00 → 07:00),
 * el mode nit passa per mitjanit.
 */
data class HorariNit(val inici: LocalTime, val fi: LocalTime, val grupsPermesos: Set<String>)

/**
 * Configuració del llançador.
 *
 * Primer es llegeix la còpia baixada del servidor de casa (vegeu [ServidorConfig]).
 * Si encara no n'hi ha cap, es fa servir `assets/configuracio.json`, que va dins de l'app.
 */
data class Configuracio(
    val contactes: List<Contacte>,
    /** Apps que surten a l'inici, per ordre: telefon, llanterna, rellotge, calculadora, camera. */
    val apps: List<String>,
    /** Mode nit, o null si no n'hi ha. */
    val modeNit: HorariNit?,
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
    /**
     * Apps integrades (de [apps]) que també es poden fer servir de nit, triades des de HA.
     * Null si el servidor no ho diu (configuració antiga): llavors val el que porta el Llançador.
     */
    val appsNit: Set<String>? = null,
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
        private val APPS_PER_DEFECTE = listOf("telefon", "llanterna")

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
                Configuracio(contactes = emptyList(), apps = APPS_PER_DEFECTE, modeNit = null)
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

            val modeNit = arrel.optJSONObject("mode_nit")?.let { nit ->
                HorariNit(
                    inici = LocalTime.parse(nit.getString("inici")),
                    fi = LocalTime.parse(nit.getString("fi")),
                    grupsPermesos = nit.optJSONArray("grups_permesos")?.let { textos(it).toSet() }
                        ?: setOf("familia")
                )
            }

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
                                deNit = element.optBoolean("nit", false),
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

            val appsNit = arrel.optJSONArray("apps_nit")?.let { textos(it).toSet() }

            val barra = arrel.optJSONArray("barra")?.let { textos(it) }
                ?.filter { it.isNotBlank() }?.distinct()?.take(4)?.takeIf { it.isNotEmpty() }

            return Configuracio(contactes, apps, modeNit, peticionsUrl, appsExtra, vpn, navegador, fons, appsNit, barra)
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
