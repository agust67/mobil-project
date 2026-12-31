package cat.casa.llancador

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Límits de temps: el navegador (amb horari i minuts) i el temps de joc.
 *
 * Temps de joc: les apps marcades com a joc a HA comparteixen uns minuts al dia, en total.
 * Quan s'acaben, el Llançador les amaga totes fins l'endemà.
 *
 * Des de HA es tria, per a feiners i per al cap de setmana, una franja horària
 * (p. ex. 17:00–20:00) i els minuts màxims del dia. Fora de la franja, o quan
 * s'acaben els minuts, el Llançador amaga el navegador (i el tanca si està obert).
 *
 * Per comptar els minuts cal el permís d'estadístiques d'ús, que es dona una vegada per USB:
 *   adb shell appops set cat.casa.llancador GET_USAGE_STATS allow
 * Sense aquest permís només es respecta l'horari.
 */
object TempsNavegador {

    /** Com està el navegador, o el temps de joc, ara mateix. */
    data class Estat(
        /** Es pot fer servir ara. */
        val permes: Boolean,
        /** Minuts que queden avui (null si no es poden comptar). */
        val minutsQueden: Int?,
        /** Quan s'ha de tornar a mirar (fi de la franja o dels minuts), en mil·lisegons. */
        val revisarA: Long?
    )

    private const val CODI_ALARMA = 4201
    private const val PREFS = "temps_navegador"
    // Per a cada app: el dia, el que ja portàvem comptat i el darrer valor del sistema (ms).
    private const val CLAU_DIA = "dia_"
    private const val CLAU_BASE = "base_ms_"
    private const val CLAU_ULTIM = "ultim_ms_"

    /** Marge mínim entre revisions quan cap app amb límit està oberta (per no gastar bateria). */
    private const val REVISIO_TANCADA_MS = 2 * 60_000L

    /** Ús d'una app avui segons el sistema: mil·lisegons, i si ara mateix està oberta. */
    private data class Us(val ms: Long, val oberta: Boolean)

    /** Franja d'avui (feiners o cap de setmana), o null si avui no es pot navegar. */
    fun franjaAvui(navegador: Navegador, avui: LocalDate = LocalDate.now()): FranjaNavegador? =
        when (avui.dayOfWeek) {
            DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> navegador.capDeSetmana
            else -> navegador.feiners
        }

    /** Cert si tenim el permís per comptar quanta estona es fa servir cada app. */
    fun comptadorDisponible(context: Context): Boolean {
        val operacions = context.getSystemService(AppOpsManager::class.java)
        val mode = operacions.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Minuts que s'ha fet servir avui l'app [paquet] (null si no es pot saber). */
    fun minutsUsatsAvui(context: Context, paquet: String): Int? =
        usAvui(context, setOf(paquet))?.let { (it.ms / 60_000L).toInt() }

    /** Minuts de joc fets avui entre totes les apps de joc (null si no es pot saber). */
    fun minutsJocAvui(context: Context, joc: TempsJoc): Int? =
        usAvui(context, joc.apps)?.let { (it.ms / 60_000L).toInt() }

    /**
     * Ús d'avui de totes les apps [paquets] sumades (null si no es pot saber).
     *
     * Quan s'amaga una app, Android esborra el seu historial d'ús (la tracta com si
     * s'hagués desinstal·lat). Per això guardem el que portem comptat avui de cada app: si el
     * comptador del sistema torna a començar, ho sumem al que ja teníem i no es regalen minuts.
     */
    @Synchronized
    private fun usAvui(context: Context, paquets: Set<String>): Us? {
        val sistema = usSistemaAvui(context, paquets) ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val avui = LocalDate.now().toString()
        val editor = prefs.edit()
        var total = 0L
        for ((paquet, us) in sistema) {
            var base = 0L
            var ultim = 0L
            if (prefs.getString(CLAU_DIA + paquet, null) == avui) {
                base = prefs.getLong(CLAU_BASE + paquet, 0L)
                ultim = prefs.getLong(CLAU_ULTIM + paquet, 0L)
            }
            // El comptador del sistema ha tornat enrere: l'historial s'ha esborrat.
            // (Un segon de marge: els dos comptadors del sistema no quadren al mil·lisegon.)
            if (us.ms + 1_000L < ultim) base += ultim
            editor.putString(CLAU_DIA + paquet, avui)
                .putLong(CLAU_BASE + paquet, base)
                .putLong(CLAU_ULTIM + paquet, us.ms)
            total += base + us.ms
        }
        editor.apply()
        return Us(total, sistema.values.any { it.oberta })
    }

    /** Ús d'avui de cada app segons l'historial del sistema (pot tornar a 0 si s'amaga l'app). */
    private fun usSistemaAvui(context: Context, paquets: Set<String>): Map<String, Us>? {
        if (!comptadorDisponible(context)) return null
        val estadistiques = context.getSystemService(UsageStatsManager::class.java)
        val iniciDia = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val ara = System.currentTimeMillis()
        val totals = mutableMapOf<String, Long>()
        // Quina pantalla té oberta cada app, i des de quan.
        val obertes = mutableMapOf<String, Pair<String?, Long>>()
        fun tancar(paquet: String, quan: Long) {
            val (_, desDe) = obertes.remove(paquet) ?: return
            totals[paquet] = (totals[paquet] ?: 0L) + (quan - desDe)
        }

        val esdeveniments = estadistiques.queryEvents(iniciDia, ara)
        val event = UsageEvents.Event()
        while (esdeveniments != null && esdeveniments.hasNextEvent()) {
            esdeveniments.getNextEvent(event)
            val paquet = event.packageName ?: continue
            if (paquet !in paquets) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val desDe = obertes[paquet]?.second ?: event.timeStamp
                    obertes[paquet] = event.className to desDe
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> tancar(paquet, event.timeStamp)
                // Quan una app passa d'una pantalla seva a una altra, la primera s'atura més tard:
                // això no vol dir que l'app s'hagi tancat.
                UsageEvents.Event.ACTIVITY_STOPPED ->
                    if (obertes[paquet]?.first == event.className) tancar(paquet, event.timeStamp)
            }
        }
        val obertesAra = obertes.keys.toSet()
        // Les que ara mateix estan obertes també compten.
        obertesAra.forEach { tancar(it, ara) }

        // Per si els esdeveniments no arriben, també mirem el resum d'ús del dia i ens quedem el més gran.
        val resums = estadistiques.queryAndAggregateUsageStats(iniciDia, ara)
        return paquets.associateWith { paquet ->
            Us(maxOf(totals[paquet] ?: 0L, resums[paquet]?.totalTimeInForeground ?: 0L), paquet in obertesAra)
        }
    }

    /**
     * Quan s'ha de tornar a mirar si s'han acabat els minuts. Si l'app està tancada, no cal
     * mirar-ho sovint: en obrir-la des de l'inici es torna a programar.
     */
    private fun properaRevisio(quedenMs: Long, oberta: Boolean): Long =
        System.currentTimeMillis() + if (oberta) quedenMs else maxOf(quedenMs, REVISIO_TANCADA_MS)

    /** Com està el navegador ara mateix segons la configuració. */
    fun estat(context: Context, config: Configuracio, obrintApp: Boolean = false): Estat {
        val navegador = config.navegador ?: return Estat(permes = true, minutsQueden = null, revisarA = null)
        val franja = franjaAvui(navegador) ?: return Estat(false, null, null)
        val ara = LocalDateTime.now()
        val horaAra = ara.toLocalTime()
        if (horaAra < franja.inici || horaAra >= franja.fi) return Estat(false, null, null)

        val zona = ZoneId.systemDefault()
        val fiFranja = ara.toLocalDate().atTime(franja.fi).atZone(zona).toInstant().toEpochMilli()
        // Sense comptador: només l'horari.
        val us = usAvui(context, setOf(navegador.paquet)) ?: return Estat(true, null, fiFranja)
        val quedenMs = franja.minuts * 60_000L - us.ms
        if (quedenMs <= 0) return Estat(false, 0, null)
        return Estat(true, minutsAmunt(quedenMs), minOf(fiFranja, properaRevisio(quedenMs, us.oberta || obrintApp)))
    }

    /** Com està el temps de joc d'avui: el comparteixen totes les apps de joc. */
    fun estatJoc(context: Context, config: Configuracio, obrintApp: Boolean = false): Estat {
        val joc = config.joc ?: return Estat(permes = true, minutsQueden = null, revisarA = null)
        val minuts = minutsJocPermesos(joc)
        if (minuts <= 0) return Estat(false, 0, null)
        // Sense comptador no es pot limitar.
        val us = usAvui(context, joc.apps) ?: return Estat(true, null, null)
        val quedenMs = minuts * 60_000L - us.ms
        if (quedenMs <= 0) return Estat(false, 0, null)
        return Estat(true, minutsAmunt(quedenMs), properaRevisio(quedenMs, us.oberta || obrintApp))
    }

    /** Minuts de joc que toquen avui (feiners o cap de setmana). */
    fun minutsJocPermesos(joc: TempsJoc, avui: LocalDate = LocalDate.now()): Int =
        when (avui.dayOfWeek) {
            DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> joc.minutsCapDeSetmana
            else -> joc.minutsFeiners
        }

    /** Minuts arrodonits amunt: mentre en quedi algun segon, no diem «0 min». */
    private fun minutsAmunt(ms: Long): Int = ((ms + 59_999L) / 60_000L).toInt()

    /** Paquets que ara no es poden fer servir per horari o per minuts (navegador i jocs). */
    fun bloquejats(context: Context, config: Configuracio): Set<String> = buildSet {
        config.navegador?.let { if (!estat(context, config).permes) add(it.paquet) }
        config.joc?.let { if (!estatJoc(context, config).permes) addAll(it.apps) }
    }

    /**
     * Programa una revisió per a quan s'acabi la franja o els minuts del navegador, s'acabi el
     * temps de joc, o comenci o acabi un mode, perquè les apps s'amaguin a l'hora
     * encara que el nen no torni a l'inici. [obrintApp]: se n'està obrint una ara mateix, i encara no
     * consta com a oberta.
     */
    fun programarRevisio(context: Context, config: Configuracio, obrintApp: Boolean = false) {
        val alarmes = context.getSystemService(AlarmManager::class.java)
        val accio = PendingIntent.getBroadcast(
            context, CODI_ALARMA, Intent(context, RevisioNavegador::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val quan = listOfNotNull(
            if (config.navegador != null) estat(context, config, obrintApp).revisarA else null,
            if (config.joc != null) estatJoc(context, config, obrintApp).revisarA else null,
            Normes.properCanviMode(config)
        ).minOrNull()
        if (quan == null) {
            alarmes.cancel(accio)
            return
        }
        // Alarma exacta (permís USE_EXACT_ALARM): amb setWindow, Android pot allargar una finestra curta
        // fins a 10 minuts, i el joc continuava obert. Un segon de marge perquè, en revisar, els minuts
        // ja s'hagin acabat; si encara no (l'app ha trigat a obrir-se), es torna a programar.
        alarmes.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quan + 1_000L, accio)
    }
}

/** Quan s'acaba la franja o els minuts, o comença o acaba un mode: torna a aplicar les apps permeses. */
class RevisioNavegador : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val resultat = goAsync()
        Thread {
            try {
                Revisions.aplicarTot(context)
            } finally {
                resultat.finish()
            }
        }.start()
    }
}
