package cat.casa.llancador

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.UserManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Instal·la les apps permeses que encara no hi són.
 *
 * Per a cada app de la configuració que porta `apk` i `sha256`: si no està instal·lada,
 * baixa l'APK del servidor de casa (LXC 108), comprova que el sha256 coincideix
 * i la instal·la sense preguntar (com a Device Owner es pot).
 *
 * Si falla, ho torna a provar com a molt cada hora. El nen no pot instal·lar res:
 * només s'instal·la el que ve de casa.
 */
object InstalladorApps {

    private const val PREFS = "installador_apps"
    private const val REINTENT_MS = 60 * 60 * 1000L
    private const val TEMPS_ESPERA_MS = 30_000

    @Volatile
    private var treballant = false

    /** Revisa la configuració i instal·la el que falti (en un fil de fons). */
    fun revisar(context: Context, config: Configuracio) {
        if (!AdministradorDispositiu.somPropietaris(context)) return
        val app = context.applicationContext
        val pendents = config.appsExtra.filter {
            it.apk != null && it.sha256 != null && !instalada(app, it.paquet)
        }
        if (pendents.isEmpty() || treballant) return
        treballant = true
        thread(name = "installar-apps") {
            try {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                for (extra in pendents) {
                    val clau = "intent_${extra.paquet}"
                    if (System.currentTimeMillis() - prefs.getLong(clau, 0L) < REINTENT_MS) continue
                    prefs.edit().putLong(clau, System.currentTimeMillis()).apply()
                    try {
                        installar(app, extra)
                        prefs.edit().remove("error_${extra.paquet}").apply()
                    } catch (e: Exception) {
                        prefs.edit().putString("error_${extra.paquet}", e.message ?: e.javaClass.simpleName).apply()
                    }
                }
            } finally {
                treballant = false
            }
        }
    }

    fun instalada(context: Context, paquet: String): Boolean = try {
        context.packageManager.getPackageInfo(paquet, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Darrer error en instal·lar aquesta app, o null (per a la línia de proves). */
    fun error(context: Context, paquet: String): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("error_$paquet", null)

    private fun installar(context: Context, extra: AppExtra) {
        val fitxer = File(context.cacheDir, "${extra.paquet}.apk")
        try {
            baixar(extra.apk!!, fitxer)
            val suma = sha256(fitxer)
            check(suma.equals(extra.sha256, ignoreCase = true)) { "sha256 no coincideix" }

            // A la versió definitiva està prohibit instal·lar apps: ho permetem només un moment.
            permetreInstallar(context, true)

            val installador = context.packageManager.packageInstaller
            val parametres = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            parametres.setAppPackageName(extra.paquet)
            val id = installador.createSession(parametres)
            installador.openSession(id).use { sessio ->
                sessio.openWrite("app.apk", 0, fitxer.length()).use { sortida ->
                    fitxer.inputStream().use { it.copyTo(sortida) }
                    sessio.fsync(sortida)
                }
                val resultat = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, ResultatInstallacio::class.java).putExtra(EXTRA_PAQUET, extra.paquet),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                sessio.commit(resultat.intentSender)
            }
        } finally {
            fitxer.delete()
        }
    }

    private fun baixar(url: String, desti: File) {
        val connexio = URL(url).openConnection() as HttpURLConnection
        try {
            connexio.connectTimeout = TEMPS_ESPERA_MS
            connexio.readTimeout = TEMPS_ESPERA_MS
            val codi = connexio.responseCode
            check(codi == HttpURLConnection.HTTP_OK) { "HTTP $codi" }
            connexio.inputStream.use { entrada -> desti.outputStream().use { entrada.copyTo(it) } }
        } finally {
            connexio.disconnect()
        }
    }

    private fun sha256(fitxer: File): String {
        val resum = MessageDigest.getInstance("SHA-256")
        fitxer.inputStream().use { entrada ->
            val memoria = ByteArray(64 * 1024)
            while (true) {
                val llegits = entrada.read(memoria)
                if (llegits < 0) break
                resum.update(memoria, 0, llegits)
            }
        }
        return resum.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * A la versió definitiva, DISALLOW_INSTALL_APPS impedeix instal·lar.
     * [permetre] = cert el treu un moment; fals el torna a posar.
     */
    fun permetreInstallar(context: Context, permetre: Boolean) {
        if (AdministradorDispositiu.esVersioDesenvolupament(context)) return
        val gestor = context.getSystemService(DevicePolicyManager::class.java)
        val admin = AdministradorDispositiu.component(context)
        if (permetre) gestor.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_APPS)
        else gestor.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_APPS)
    }

    const val EXTRA_PAQUET = "cat.casa.llancador.PAQUET"
}

/** Rep el resultat de cada instal·lació i torna a tancar el permís d'instal·lar. */
class ResultatInstallacio : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val estat = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val paquet = intent.getStringExtra(InstalladorApps.EXTRA_PAQUET) ?: return
        val prefs = context.getSharedPreferences("installador_apps", Context.MODE_PRIVATE)
        if (estat == PackageInstaller.STATUS_SUCCESS) {
            prefs.edit().remove("error_$paquet").apply()
            // Si és l'app de la VPN, la fem obligatòria de seguida.
            VpnObligatoria.aplicar(context, Configuracio.llegir(context))
        } else {
            val missatge = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "estat $estat"
            prefs.edit().putString("error_$paquet", missatge).apply()
        }
        InstalladorApps.permetreInstallar(context, false)
    }
}
