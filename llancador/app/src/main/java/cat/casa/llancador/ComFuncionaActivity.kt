package cat.casa.llancador

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.format.TextStyle
import java.util.Locale

/**
 * «Com funciona el meu mòbil»: explica al nen, en llenguatge clar,
 * les normes del mòbil. Part del text surt de la configuració
 * (contactes, modes, temps de joc), així sempre està al dia.
 */
class ComFuncionaActivity : AppCompatActivity() {

    private lateinit var contingut: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_com_funciona)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.com_funciona)) { vista, insets ->
            val barres = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            vista.setPadding(barres.left, barres.top, barres.right, barres.bottom)
            insets
        }
        contingut = findViewById(R.id.contingut_com_funciona)

        val config = Configuracio.llegir(this)
        val noms = config.contactes.joinToString(", ") { it.nom }

        afegirApartat(R.string.cf_trucades_titol, getString(R.string.cf_trucades_text, noms))
        config.modes.filter { it.franges.isNotEmpty() }.forEach { afegirApartat(it.nom, textMode(config, it)) }
        config.joc?.let { joc ->
            val nomsJocs = config.appsExtra.filter { it.paquet in joc.apps }.joinToString(", ") { it.nom }
            afegirApartat(
                R.string.cf_joc_titol,
                getString(R.string.cf_joc_text, nomsJocs, joc.minutsFeiners, joc.minutsCapDeSetmana)
            )
        }
        afegirApartat(R.string.cf_apps_titol, getString(R.string.cf_apps_text))
        afegirApartat(R.string.cf_emergencia_titol, getString(R.string.cf_emergencia_text))
        afegirApartat(R.string.cf_ubicacio_titol, getString(R.string.cf_ubicacio_text))
        afegirApartat(R.string.cf_normes_titol, getString(R.string.cf_normes_text))
    }

    /** Horari del mode (els dies que coincideixen, junts), apps que bloqueja i amb qui es pot parlar. */
    private fun textMode(config: Configuracio, mode: Mode): String {
        val linies = mutableListOf<String>()
        mode.franges.entries.sortedBy { it.key }.groupBy({ it.value }, { it.key }).forEach { (franja, dies) ->
            val nomsDies = dies.joinToString(", ") { it.getDisplayName(TextStyle.FULL, CATALA) }
                .replaceFirstChar { it.uppercase() }
            linies += getString(R.string.cf_mode_horari, nomsDies, franja.inici.toString(), franja.fi.toString())
        }
        val bloquejades = config.apps.filter { it in mode.appsBloquejades }.mapNotNull { NOMS_INTEGRADES[it] }
            .map { getString(it) } +
            config.appsExtra.filter { it.casella && it.paquet in mode.appsBloquejades }.map { it.nom }
        if (bloquejades.isNotEmpty()) {
            linies += getString(R.string.cf_mode_sense_apps, bloquejades.joinToString(", "))
        }
        val contactes = config.contactes.filter { it.grup in mode.grupsPermesos }
        linies += if (contactes.isEmpty()) getString(R.string.cf_mode_sense_contactes)
        else getString(R.string.cf_mode_contactes, contactes.joinToString(", ") { it.nom })
        return linies.joinToString("\n")
    }

    private fun afegirApartat(titol: Int, text: String) = afegirApartat(getString(titol), text)

    private fun afegirApartat(titol: String, text: String) {
        val densitat = resources.displayMetrics.density
        contingut.addView(TextView(this).apply {
            this.text = titol
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, (24 * densitat).toInt(), 0, (6 * densitat).toInt())
        })
        contingut.addView(TextView(this).apply {
            this.text = text
            setTextColor(Color.rgb(0xDD, 0xDD, 0xE4))
            textSize = 17f
            setLineSpacing(0f, 1.2f)
        })
    }

    private companion object {
        val CATALA: Locale = Locale.forLanguageTag("ca")
        val NOMS_INTEGRADES = mapOf(
            "rellotge" to R.string.app_rellotge,
            "calculadora" to R.string.app_calculadora,
            "camera" to R.string.app_camera,
            "llanterna" to R.string.app_llanterna,
            "com_funciona" to R.string.app_com_funciona,
            "fons" to R.string.app_fons
        )
    }
}
