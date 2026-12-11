package cat.casa.llancador

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Fons de pantalla aprovats.
 *
 * A casa es posen les imatges a la carpeta de fons del servidor, i la configuració
 * en porta la llista d'adreces. El mòbil les baixa (una vegada) i el nen en tria una
 * des de «Fons de pantalla». Només es poden triar les que venen de casa.
 */
object FonsPantalla {

    private const val PREFS = "fons_pantalla"
    private const val CLAU_TRIAT = "triat"
    private const val TEMPS_ESPERA_MS = 15_000

    /** Carpeta on guardem les imatges baixades. */
    private fun carpeta(context: Context): File = File(context.filesDir, "fons").apply { mkdirs() }

    /** Fitxer local d'una adreça (nom fix a partir de l'adreça, perquè no es baixi dues vegades). */
    fun fitxer(context: Context, adreca: String): File {
        val resum = MessageDigest.getInstance("SHA-256").digest(adreca.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        return File(carpeta(context), "$resum.jpg")
    }

    /**
     * Baixa la imatge si encara no la tenim. Torna el fitxer, o null si no s'ha pogut.
     * S'ha de cridar des d'un fil de fons.
     */
    fun baixar(context: Context, adreca: String): File? {
        val desti = fitxer(context, adreca)
        if (desti.exists() && desti.length() > 0) return desti
        val temporal = File(desti.parentFile, desti.name + ".part")
        return runCatching {
            val connexio = URL(adreca).openConnection() as HttpURLConnection
            try {
                connexio.connectTimeout = TEMPS_ESPERA_MS
                connexio.readTimeout = TEMPS_ESPERA_MS
                if (connexio.responseCode != HttpURLConnection.HTTP_OK) error("HTTP ${connexio.responseCode}")
                connexio.inputStream.use { entrada -> temporal.outputStream().use { entrada.copyTo(it) } }
            } finally {
                connexio.disconnect()
            }
            if (!temporal.renameTo(desti)) error("no s'ha pogut desar")
            desti
        }.getOrElse {
            temporal.delete()
            null
        }
    }

    /** Miniatura petita d'una imatge baixada (per a la graella), o null si no es pot llegir. */
    fun miniatura(fitxer: File, ampleMaxim: Int): Bitmap? {
        val mides = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(fitxer.path, mides)
        if (mides.outWidth <= 0) return null
        var escala = 1
        while (mides.outWidth / (escala * 2) >= ampleMaxim) escala *= 2
        return BitmapFactory.decodeFile(fitxer.path, BitmapFactory.Options().apply { inSampleSize = escala })
    }

    /**
     * Posa la imatge com a fons de la pantalla d'inici o, si [bloqueig] és cert, de la pantalla
     * bloquejada. Així cada una pot tenir un fons diferent, com a l'iPhone.
     * (Si la pantalla bloquejada encara feia servir el mateix fons que l'inici, en canviar el de
     * l'inici Android li deixa l'anterior.)
     */
    fun posar(context: Context, fitxer: File, bloqueig: Boolean = false): Boolean {
        val gestor = WallpaperManager.getInstance(context)
        val on = if (bloqueig) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
        val ok = runCatching {
            fitxer.inputStream().use { gestor.setStream(it, null, true, on) }
        }.isSuccess
        if (ok && !bloqueig) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CLAU_TRIAT, fitxer.name).apply()
        return ok
    }

    /** Cert si el nen ja ha triat algun fons dels aprovats (si no, l'inici fa servir el fons de color). */
    fun triat(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAU_TRIAT, null) != null

    /** Esborra les imatges baixades que ja no són a la llista de casa. */
    fun netejar(context: Context, adreces: List<String>) {
        val vigents = adreces.map { fitxer(context, it).name }.toSet()
        carpeta(context).listFiles()?.filter { it.name !in vigents }?.forEach { it.delete() }
    }
}
