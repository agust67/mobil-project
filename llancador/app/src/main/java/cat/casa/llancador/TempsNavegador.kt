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
 * Navegador amb horari i límit de temps.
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

    /** Com està el navegador ara mateix. */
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
    private const val CLAU_DIA = "dia"
    private const val CLAU_PAQUET = "paquet"
    private const val CLAU_BASE = "base"
    private const val CLAU_ULTIM = "ultim"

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

    /**
     * Minuts que s'ha fet servir avui l'app [paquet] (null si no es pot saber).
     *
     * Quan s'amaga una app, Android esborra el seu historial d'ús (la tracta com si
     * s'hagués desinstal·lat). Per això guardem el que portem comptat avui: si el
     * comptador del sistema torna a començar, ho sumem al que ja teníem i no es
     * regalen minuts.
     */
    @Synchronized
    fun minutsUsatsAvui(context: Context, paquet: String): Int? {
        val sistema = minutsSistemaAvui(context, paquet) ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val avui = LocalDate.now().toString()
        var base = 0
        var ultim = 0
        if (prefs.getString(CLAU_DIA, null) == avui && prefs.getString(CLAU_PAQUET, null) == paquet) {
            base = prefs.getInt(CLAU_BASE, 0)
            ultim = prefs.getInt(CLAU_ULTIM, 0)
        }
        // El comptador del sistema ha tornat enrere: l'historial s'ha esborrat.
        if (sistema < ultim) base += ultim
        prefs.edit()
            .putString(CLAU_DIA, avui)
            .putString(CLAU_PAQUET, paquet)
            .putInt(CLAU_BASE, base)
            .putInt(CLAU_ULTIM, sistema)
            .apply()
        return base + sistema
    }

    /** Minuts d'ús d'avui segons l'historial del sistema (pot tornar a 0 si s'amaga l'app). */
    private fun minutsSistemaAvui(context: Context, paquet: String): Int? {
        if (!comptadorDisponible(context)) return null
        val estadistiques = context.getSystemService(UsageStatsManager::class.java)
        val zona = ZoneId.systemDefault()
        val iniciDia = LocalDate.now().atStartOfDay(zona).toInstant().toEpochMilli()
        val ara = System.currentTimeMillis()
        val esdeveniments = estadistiques.queryEvents(iniciDia, ara) ?: return 0
        val event = UsageEvents.Event()
        var total = 0L
        var obertDes: Long? = null
        while (esdeveniments.hasNextEvent()) {
            esdeveniments.getNextEvent(event)
            if (event.packageName != paquet) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (obertDes == null) obertDes = event.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    obertDes?.let { total += event.timeStamp - it }
                    obertDes = null
                }
            }
        }
        // Si ara mateix està obert, també compta.
        obertDes?.let { total += ara - it }
        // Per si els esdeveniments no arriben, també mirem el resum d'ús del dia i ens quedem el més gran.
        val resum = minutsResumAvui(context, paquet) ?: 0
        return maxOf((total / 60_000L).toInt(), resum)
    }

    /** Minuts d'ús avui segons el resum del sistema (totalTimeInForeground), o null si no n'hi ha. */
    fun minutsResumAvui(context: Context, paquet: String): Int? {
        val estadistiques = context.getSystemService(UsageStatsManager::class.java)
        val iniciDia = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val resum = estadistiques.queryAndAggregateUsageStats(iniciDia, System.currentTimeMillis())[paquet]
            ?: return null
        return (resum.totalTimeInForeground / 60_000L).toInt()
    }

    /** Proves: quants esdeveniments d'ús veu el Llançador avui (de totes les apps, i del [paquet]). */
    fun diagnosi(context: Context, paquet: String): String {
        if (!comptadorDisponible(context)) return "sense permís"
        val estadistiques = context.getSystemService(UsageStatsManager::class.java)
        val iniciDia = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val esdeveniments = estadistiques.queryEvents(iniciDia, System.currentTimeMillis()) ?: return "events null"
        val event = UsageEvents.Event()
        var tots = 0
        var seus = 0
        while (esdeveniments.hasNextEvent()) {
            esdeveniments.getNextEvent(event)
            tots++
            if (event.packageName == paquet) seus++
        }
        return "ev $tots/$seus · resum ${minutsResumAvui(context, paquet) ?: "-"}"
    }

    /** Com està el navegador ara mateix segons la configuració. */
    fun estat(context: Context, config: Configuracio): Estat {
        val navegador = config.navegador ?: return Estat(permes = true, minutsQueden = null, revisarA = null)
        val franja = franjaAvui(navegador) ?: return Estat(false, null, null)
        val ara = LocalDateTime.now()
        val horaAra = ara.toLocalTime()
        if (horaAra < franja.inici || horaAra >= franja.fi) return Estat(false, null, null)

        val zona = ZoneId.systemDefault()
        val fiFranja = ara.toLocalDate().atTime(franja.fi).atZone(zona).toInstant().toEpochMilli()
        val usats = minutsUsatsAvui(context, navegador.paquet)
        if (usats == null) {
            // Sense comptador: només l'horari.
            return Estat(true, null, fiFranja)
        }
        val queden = franja.minuts - usats
        if (queden <= 0) return Estat(false, 0, null)
        val fiMinuts = System.currentTimeMillis() + queden * 60_000L
        return Estat(true, queden, minOf(fiFranja, fiMinuts))
    }

    /** Cert si l'app [paquet] és el navegador amb horari i ara no es pot fer servir. */
    fun bloquejat(context: Context, config: Configuracio, paquet: String): Boolean {
        val navegador = config.navegador ?: return false
        return navegador.paquet == paquet && !estat(context, config).permes
    }

    /**
     * Si ara es pot navegar, programa una revisió per a quan s'acabi la franja o els minuts,
     * perquè el navegador s'amagui encara que el nen no torni a l'inici.
     */
    fun programarRevisio(context: Context, config: Configuracio) {
        val alarmes = context.getSystemService(AlarmManager::class.java)
        val accio = PendingIntent.getBroadcast(
            context, CODI_ALARMA, Intent(context, RevisioNavegador::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val quan = if (config.navegador != null) estat(context, config).revisarA else null
        if (quan == null) {
            alarmes.cancel(accio)
            return
        }
        // Uns segons de marge perquè, en revisar, els minuts ja s'hagin acabat. Una alarma
        // normal la pot endarrerir Android uns quants minuts; amb una finestra de 30 segons
        // salta a temps (mentre es navega, el mòbil està despert).
        alarmes.setWindow(AlarmManager.RTC_WAKEUP, quan + 15_000L, 30_000L, accio)
    }
}

/** Quan s'acaba la franja o els minuts: torna a aplicar les apps permeses (i amaga el navegador). */
class RevisioNavegador : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val resultat = goAsync()
        Thread {
            try {
                val config = Configuracio.llegir(context)
                AppsGestionades.aplicar(context, config)
                TempsNavegador.programarRevisio(context, config)
                // Amagar l'app no la tanca si està oberta: tornem a l'inici, i com que està
                // amagada ja no s'hi pot tornar. (Com a Device Owner podem obrir l'inici des
                // d'aquí, encara que el Llançador no estigui en primer pla.)
                val navegador = config.navegador
                if (navegador != null && TempsNavegador.bloquejat(context, config, navegador.paquet)) {
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                    }
                }
            } finally {
                resultat.finish()
            }
        }.start()
    }
}
