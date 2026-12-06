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
 * o si a casa hi ha un APK diferent del que vam instal·lar (una versió nova),
 * baixa l'APK del servidor de casa (LXC 108), comprova que el sha256 coincideix
 * i la instal·la o l'actualitza sense preguntar (com a Device Owner es pot).
 * Mai instal·la una versió més antiga de la que ja hi ha.
 *
 * Si falla, ho torna a provar com a molt cada hora. El nen no pot instal·lar res:
 * només s'instal·la el que ve de casa.
 */
object InstalladorApps {

    private const val PREFS = "installador_apps"
    private const val REINTENT_MS = 60 * 60 * 1000L
    private const val REINTENT_XARXA_MS = 2 * 60 * 1000L
    private const val TEMPS_ESPERA_MS = 30_000

    @Volatile
    private var treballant = false

    /** Revisa la configuració i instal·la el que falti (en un fil de fons). */
    fun revisar(context: Context, config: Configuracio) {
        if (!AdministradorDispositiu.somPropietaris(context)) return
        val app = context.applicationContext
        val prefsPendents = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pendents = config.appsExtra.filter {
            it.apk != null && it.sha256 != null &&
                (!instalada(app, it.paquet) ||
                    !it.sha256.equals(prefsPendents.getString(CLAU_SHA + it.paquet, null), ignoreCase = true))
        }
        if (pendents.isEmpty() || treballant) return
        treballant = true
        thread(name = "installar-apps") {
            try {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                for (extra in pendents) {
                    // Si ja ho hem provat amb aquest mateix APK fa poc, esperem: una hora si l'APK
                    // ha fallat, i només un parell de minuts si va fallar la xarxa (p. ex. la VPN
                    // encara s'estava connectant).
                    val clau = "intent_${extra.paquet}"
                    val clauSha = "intent_sha_${extra.paquet}"
                    val clauXarxa = "error_xarxa_${extra.paquet}"
                    val mateixApk = extra.sha256 == prefs.getString(clauSha, null)
                    val espera = if (prefs.getBoolean(clauXarxa, false)) REINTENT_XARXA_MS else REINTENT_MS
                    if (mateixApk && System.currentTimeMillis() - prefs.getLong(clau, 0L) < espera) continue
                    prefs.edit().putLong(clau, System.currentTimeMillis()).putString(clauSha, extra.sha256).apply()
                    try {
                        installar(app, extra)
                        prefs.edit().remove("error_${extra.paquet}").remove(clauXarxa).apply()
                    } catch (e: Exception) {
                        prefs.edit()
                            .putString("error_${extra.paquet}", e.message ?: e.javaClass.simpleName)
                            .putBoolean(clauXarxa, e is java.io.IOException)
                            .apply()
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

            // Comprovem que l'APK és de l'app que diu ser, i que no és més antic que l'instal·lat.
            val gestor = context.packageManager
            val arxiu = gestor.getPackageArchiveInfo(fitxer.path, 0)
            check(arxiu != null && arxiu.packageName == extra.paquet) { "l'APK no és de ${extra.paquet}" }
            if (instalada(context, extra.paquet)) {
                val actual = gestor.getPackageInfo(extra.paquet, 0).longVersionCode
                if (arxiu.longVersionCode <= actual) {
                    // Ja tenim aquesta versió (o una de més nova): l'anotem i no fem res més.
                    marcarInstallat(context, extra.paquet, suma)
                    return
                }
            }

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
                    Intent(context, ResultatInstallacio::class.java)
                        .putExtra(EXTRA_PAQUET, extra.paquet)
                        .putExtra(EXTRA_SHA256, suma),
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

    /** Anota que l'APK amb aquest sha256 ja és el que hi ha instal·lat. */
    fun marcarInstallat(context: Context, paquet: String, sha256: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLAU_SHA + paquet, sha256)
            .remove("error_$paquet")
            .apply()
    }

    private const val CLAU_SHA = "sha_"
    const val EXTRA_PAQUET = "cat.casa.llancador.PAQUET"
    const val EXTRA_SHA256 = "cat.casa.llancador.SHA256"
}

/** Rep el resultat de cada instal·lació i torna a tancar el permís d'instal·lar. */
class ResultatInstallacio : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val estat = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val paquet = intent.getStringExtra(InstalladorApps.EXTRA_PAQUET) ?: return
        val prefs = context.getSharedPreferences("installador_apps", Context.MODE_PRIVATE)
        if (estat == PackageInstaller.STATUS_SUCCESS) {
            prefs.edit().remove("error_$paquet").apply()
            intent.getStringExtra(InstalladorApps.EXTRA_SHA256)?.let {
                InstalladorApps.marcarInstallat(context, paquet, it)
            }
            // Si és l'app de la VPN, la fem obligatòria de seguida.
            VpnObligatoria.aplicar(context, Configuracio.llegir(context))
        } else {
            val missatge = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "estat $estat"
            prefs.edit().putString("error_$paquet", missatge).apply()
        }
        InstalladorApps.permetreInstallar(context, false)
    }
}
