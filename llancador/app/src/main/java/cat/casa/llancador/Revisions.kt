package cat.casa.llancador

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Revisions que es fan encara que el Llançador no sigui a la pantalla.
 *
 * - [aplicarTot]: aplica les normes de la configuració que tenim (apps permeses, instal·lacions,
 *   VPN i alarmes del navegador, dels jocs i dels modes). Si s'acaba d'amagar alguna app (p. ex. ha
 *   començat el mode nit mentre el nen la feia servir), torna a l'inici: amagar una app no la
 *   tanca si està oberta.
 * - Cada 15 minuts ([RevisioPeriodica]): baixa la configuració de casa i ho torna a aplicar.
 *   Així els canvis de HA arriben encara que el nen estigui en una altra app, i a casa
 *   saben que el mòbil continua connectat.
 */
object Revisions {

    private const val CODI_PERIODICA = 4202
    private const val CADA_MS = 15 * 60 * 1000L

    /** Aplica totes les normes. Torna les apps que s'acaben d'amagar. Cal cridar-ho fora del fil principal. */
    fun aplicarTot(context: Context): Set<String> {
        val app = context.applicationContext
        val config = Configuracio.llegir(app)
        val amagades = AppsGestionades.aplicar(app, config)
        InstalladorApps.revisar(app, config)
        VpnObligatoria.aplicar(app, config)
        TempsNavegador.programarRevisio(app, config)
        if (amagades.isNotEmpty()) {
            // Com a Device Owner podem obrir l'inici des d'aquí, encara que no estiguem en primer pla.
            runCatching {
                app.startActivity(
                    Intent(app, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }
        }
        return amagades
    }

    /** Programa la propera revisió periòdica (d'aquí a 15 minuts). */
    fun programarPeriodica(context: Context) {
        val alarmes = context.getSystemService(AlarmManager::class.java)
        val accio = PendingIntent.getBroadcast(
            context, CODI_PERIODICA, Intent(context, RevisioPeriodica::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // «AllowWhileIdle»: també amb la pantalla apagada (Android la pot endarrerir una mica).
        alarmes.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + CADA_MS, accio)
    }

    /** Si encara no hi ha cap revisió periòdica programada (p. ex. després de reiniciar), en programa una. */
    fun assegurarPeriodica(context: Context) {
        val existent = PendingIntent.getBroadcast(
            context, CODI_PERIODICA, Intent(context, RevisioPeriodica::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existent == null) programarPeriodica(context)
    }
}

/** Cada 15 minuts: baixa la configuració de casa i torna a aplicar les normes. */
class RevisioPeriodica : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val resultat = goAsync()
        Revisions.programarPeriodica(context)
        ServidorConfig.actualitzarSiCal(context, forcar = true) {
            Thread {
                try {
                    Revisions.aplicarTot(context)
                } finally {
                    resultat.finish()
                }
            }.start()
        }
    }
}
