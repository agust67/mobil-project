package cat.casa.llancador

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager

/**
 * Quines apps del mòbil es poden fer servir.
 *
 * Com a Device Owner, amaguem del sistema totes les apps amb icona que no estiguin
 * permeses per la configuració. Una app amagada no es pot obrir per cap camí
 * (ni des d'una notificació, ni des d'un enllaç). Quan la permeten, es torna a mostrar.
 *
 * Mai s'amaguen les apps imprescindibles: el Llançador, Telèfon (trucades),
 * Missatges (SMS), el teclat, Ajustos ni les del sistema sense icona.
 */
object AppsGestionades {

    private const val PREFS = "apps_gestionades"
    private const val CLAU_AMAGADES = "amagades"

    /** Apps que no s'amaguen mai, encara que tinguin icona. */
    private val SEMPRE_VISIBLES = setOf(
        "com.android.settings",
        "com.android.systemui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller"
    )

    /** Apps integrades del Llançador que obren una app del sistema, i com s'obren. */
    private fun intencioIntegrada(id: String): Intent? = when (id) {
        "rellotge" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        "calculadora" -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
        "camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        else -> null
    }

    private val IDS_INTEGRATS = listOf("rellotge", "calculadora", "camera")

    /** Si cada app integrada es pot fer servir de nit quan HA encara no ho diu. */
    private val INTEGRADES_DE_NIT = mapOf("rellotge" to true, "calculadora" to false, "camera" to false)

    /**
     * El Rellotge no s'amaga mai del sistema de nit (només en treiem la icona de l'inici):
     * una app amagada no pot fer sonar les alarmes del matí.
     */
    private const val MAI_AMAGAR_DE_NIT = "rellotge"

    /** Paquet de l'app que obriria aquesta intenció, o null si no n'hi ha cap (o n'hi ha més d'una). */
    private fun paquetQueObre(context: Context, intencio: Intent): String? {
        val info = context.packageManager.resolveActivity(intencio, PackageManager.MATCH_DEFAULT_ONLY)
            ?: return null
        val paquet = info.activityInfo?.packageName ?: return null
        // «android» és el selector del sistema (hi ha més d'una app que ho pot obrir): no ens serveix.
        return paquet.takeIf { it != "android" }
    }

    /**
     * Paquet de cada app integrada (rellotge, calculadora, càmera). Una app amagada ja no
     * es pot trobar, per això ens en guardem el paquet mentre encara és visible.
     */
    private fun paquetsIntegrats(context: Context): Map<String, String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val resultat = mutableMapOf<String, String>()
        for (id in IDS_INTEGRATS) {
            val trobat = intencioIntegrada(id)?.let { paquetQueObre(context, it) }
            val desat = prefs.getString("integrada_$id", null)
            val paquet = trobat ?: desat ?: continue
            resultat[id] = paquet
            if (trobat != null && trobat != desat) prefs.edit().putString("integrada_$id", trobat).apply()
        }
        return resultat
    }

    /** Apps imprescindibles que no s'han d'amagar mai. */
    private fun imprescindibles(context: Context): Set<String> {
        val resultat = SEMPRE_VISIBLES.toMutableSet()
        resultat += context.packageName
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { resultat += it }
        Telephony.Sms.getDefaultSmsPackage(context)?.let { resultat += it }
        // El teclat actiu (p. ex. «com.android.inputmethod.latin/.LatinIME»).
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')?.let { resultat += it }
        return resultat
    }

    /** Apps que ara mateix tenen icona per obrir-les (no inclou les que ja hem amagat). */
    private fun appsAmbIcona(context: Context): Set<String> {
        val intencio = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return context.packageManager.queryIntentActivities(intencio, 0)
            .map { it.activityInfo.packageName }
            .toSet()
    }

    /**
     * Amaga les apps no permeses i torna a mostrar les que ara ho són.
     * Al mode nit també amaga les apps «només de dia» (així no s'obren ni des d'una notificació).
     * Només fa res si som Device Owner. Torna les apps que s'acaben d'amagar.
     */
    fun aplicar(context: Context, config: Configuracio): Set<String> {
        if (!AdministradorDispositiu.somPropietaris(context)) return emptySet()
        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val jaAmagades = prefs.getStringSet(CLAU_AMAGADES, emptySet())!!.toMutableSet()

        val integrades = paquetsIntegrats(context)
        val nit = Normes.modeNitActiu(config)
        // El navegador amb horari només és permès dins la seva franja i mentre quedin minuts.
        // De nit, només les apps permeses de nit (i les que no tenen casella, com Tailscale o ntfy).
        val permeses = imprescindibles(context) +
            config.appsExtra
                .filter { !nit || it.deNit || !it.casella }
                .map { it.paquet }
                .filterNot { TempsNavegador.bloquejat(context, config, it) } +
            config.apps
                .filter { id ->
                    !nit || id == MAI_AMAGAR_DE_NIT ||
                        Normes.integradaDeNit(config, id, INTEGRADES_DE_NIT[id] ?: true)
                }
                .mapNotNull { integrades[it] }
        val araAmagades = mutableSetOf<String>()

        // Tornem a mostrar les amagades que ara estan permeses.
        for (paquet in jaAmagades.toList()) {
            if (paquet in permeses &&
                runCatching { gestor.setApplicationHidden(admin, paquet, false) }.isSuccess
            ) {
                jaAmagades -= paquet
            }
        }
        // Amaguem les que tenen icona i no estan permeses.
        for (paquet in appsAmbIcona(context)) {
            if (paquet in permeses) continue
            val resultat = runCatching { gestor.setApplicationHidden(admin, paquet, true) }
            if (resultat.getOrDefault(false)) {
                jaAmagades += paquet
                araAmagades += paquet
            } else {
                android.util.Log.w("Llancador", "No s'ha pogut amagar $paquet: ${resultat.exceptionOrNull() ?: "el sistema ho ha refusat"}")
            }
        }
        prefs.edit().putStringSet(CLAU_AMAGADES, jaAmagades).apply()
        return araAmagades
    }

    /** Torna a mostrar totes les apps que havíem amagat (en deixar de gestionar). */
    fun mostrarTotes(context: Context) {
        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val amagades = prefs.getStringSet(CLAU_AMAGADES, emptySet())!!
        val queden = amagades.filterNot { paquet ->
            runCatching { gestor.setApplicationHidden(admin, paquet, false) }.isSuccess
        }.toSet()
        prefs.edit().putStringSet(CLAU_AMAGADES, queden).apply()
    }

    /** Quantes apps tenim amagades (per a la línia de proves). */
    fun quantesAmagades(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(CLAU_AMAGADES, emptySet())!!.size
}
