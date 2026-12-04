package cat.casa.llancador

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Tailscale obligatori.
 *
 * Quan l'app de Tailscale ja està instal·lada (ve de casa, com les altres), el Llançador:
 * - la posa com a VPN sempre activa i amb bloqueig: sense VPN no hi ha internet;
 * - li fixa l'exit node del nen (LXC 106, el filtre), i amaga el selector d'exit nodes;
 * - li treu el botó de desconnectar i la part de «fer d'exit node».
 *
 * L'entrada a Tailscale es fa amb una clau d'un sol ús que l'adult passa per USB
 * (vegeu [ClauTailscale]); així no cal navegador i la clau no passa pel servidor.
 */
object VpnObligatoria {

    private const val PREFS = "vpn_obligatoria"
    private const val CLAU_AUTH = "clau_auth"

    fun aplicar(context: Context, config: Configuracio) {
        if (!AdministradorDispositiu.somPropietaris(context)) return
        val vpn = config.vpn ?: return
        if (!InstalladorApps.instalada(context, vpn.paquet)) return

        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)

        // Normes de Tailscale (claus de configuració gestionada de Tailscale per a Android).
        val normes = Bundle().apply {
            vpn.exitNode?.let { putString("ExitNodeID", it) }
            putString("ExitNodesPicker", "hide")
            putString("ExitNodeAllowLANAccess", "never")
            putString("AdvertiseExitNode", "never")
            putString("RunExitNode", "hide")
            putString("AllowIncomingConnections", "never")
            putString("UseTailscaleDNSSettings", "always")
            putString("UseTailscaleSubnets", "always")
            putBoolean("ForceEnabled", true)
            putString("ManagedByOrganizationName", context.getString(R.string.vpn_gestionat_per))
            putString("OnboardingFlow", "hide")
            prefs(context).getString(CLAU_AUTH, null)?.let { putString("AuthKey", it) }
        }
        runCatching { gestor.setApplicationRestrictions(admin, vpn.paquet, normes) }

        // VPN sempre activa amb bloqueig (lockdown). Com a Device Owner, no cal que el nen accepti res.
        runCatching { gestor.setAlwaysOnVpnPackage(admin, vpn.paquet, true) }
    }

    /** Desfà la VPN obligatòria (en deixar de gestionar). */
    fun treure(context: Context) {
        if (!AdministradorDispositiu.somPropietaris(context)) return
        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)
        runCatching { gestor.setAlwaysOnVpnPackage(admin, null, false) }
        Configuracio.llegir(context).vpn?.let { vpn ->
            runCatching { gestor.setApplicationRestrictions(admin, vpn.paquet, Bundle()) }
        }
    }

    /**
     * Desa la clau d'entrada a Tailscale, l'aplica i obre Tailscale en primer pla:
     * si no s'obre mai, Android la deixa en segon pla sense xarxa i no arriba a entrar.
     * L'adult només ha de tocar «Log in».
     */
    fun desarClau(context: Context, clau: String) {
        prefs(context).edit().putString(CLAU_AUTH, clau).apply()
        val config = Configuracio.llegir(context)
        aplicar(context, config)
        val paquet = config.vpn?.paquet ?: return
        context.packageManager.getLaunchIntentForPackage(paquet)?.let { obrir ->
            runCatching { context.startActivity(obrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Cert si la VPN obligatòria està activa (per a la línia de proves). */
    fun activa(context: Context): Boolean {
        if (!AdministradorDispositiu.somPropietaris(context)) return false
        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)
        val paquet = runCatching { gestor.getAlwaysOnVpnPackage(admin) }.getOrNull()
        return paquet != null && paquet == Configuracio.llegir(context).vpn?.paquet
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Rep la clau d'entrada a Tailscale per USB, des de l'ordinador:
 *
 *   adb shell am broadcast -n cat.casa.llancador/.ClauTailscale --es clau tskey-auth-…
 *
 * Només ho pot enviar l'ordinador per USB (cal el permís DUMP, que cap app normal té).
 */
class ClauTailscale : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clau = intent.getStringExtra("clau")?.trim() ?: return
        if (!clau.startsWith("tskey-")) return
        VpnObligatoria.desarClau(context, clau)
    }
}
