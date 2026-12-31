package cat.casa.llancador

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

/**
 * «Fons de pantalla»: graella amb els fons aprovats que venen de casa.
 * A dalt es tria on es vol posar (inici o pantalla bloquejada) i, en tocar un fons,
 * es posa allà. Així l'inici i la pantalla bloquejada poden tenir fons diferents.
 */
class FonsActivity : AppCompatActivity() {

    private lateinit var graella: LinearLayout
    private lateinit var textEstat: TextView
    private lateinit var botoInici: TextView
    private lateinit var botoBloqueig: TextView

    /** Cert si el fons que es toqui és per a la pantalla bloquejada; fals, per a l'inici. */
    private var perBloqueig = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_fons)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.fons)) { vista, insets ->
            val barres = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            vista.setPadding(barres.left, barres.top, barres.right, barres.bottom)
            insets
        }
        graella = findViewById(R.id.graella_fons)
        textEstat = findViewById(R.id.text_estat_fons)
        botoInici = findViewById(R.id.boto_fons_inici)
        botoBloqueig = findViewById(R.id.boto_fons_bloqueig)
        botoInici.setOnClickListener { triarDesti(false) }
        botoBloqueig.setOnClickListener { triarDesti(true) }
        triarDesti(false)
        carregar()
    }

    override fun onResume() {
        super.onResume()
        // Si ha quedat oberta i ara un mode la bloqueja (o l'han desactivat), torna a l'inici.
        if (!permesa()) finish()
    }

    private fun permesa(): Boolean {
        val config = Configuracio.llegir(this)
        return CLAU in config.apps && !Normes.appBloquejada(config, CLAU)
    }

    /** Marca on es posarà el fons: inici o pantalla bloquejada. */
    private fun triarDesti(bloqueig: Boolean) {
        perBloqueig = bloqueig
        botoInici.isSelected = !bloqueig
        botoBloqueig.isSelected = bloqueig
    }

    /** Baixa (si cal) els fons aprovats en un fil de fons i els va posant a la graella. */
    private fun carregar() {
        val adreces = Configuracio.llegir(this).fons
        if (adreces.isEmpty()) {
            textEstat.setText(R.string.fons_cap)
            return
        }
        textEstat.setText(R.string.fons_baixant)
        val ample = resources.displayMetrics.widthPixels / COLUMNES
        val app = applicationContext
        Thread {
            FonsPantalla.netejar(app, adreces)
            val fitxers = adreces.mapNotNull { FonsPantalla.baixar(app, it) }
            val miniatures = fitxers.mapNotNull { f -> FonsPantalla.miniatura(f, ample)?.let { f to it } }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                textEstat.visibility = if (miniatures.isEmpty()) View.VISIBLE else View.GONE
                if (miniatures.isEmpty()) textEstat.setText(R.string.fons_error)
                dibuixar(miniatures)
            }
        }.start()
    }

    private fun dibuixar(miniatures: List<Pair<File, android.graphics.Bitmap>>) {
        graella.removeAllViews()
        val marge = (6 * resources.displayMetrics.density).toInt()
        val ampleCasella = (resources.displayMetrics.widthPixels - marge * 2 * (COLUMNES + 2)) / COLUMNES
        miniatures.chunked(COLUMNES).forEach { grup ->
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            grup.forEach { (fitxer, imatge) ->
                val vista = ImageView(this).apply {
                    setImageBitmap(imatge)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    setBackgroundResource(R.drawable.fons_miniatura)
                    contentDescription = getString(R.string.fons_titol)
                    setOnClickListener { triar(fitxer) }
                }
                // Proporció de pantalla de mòbil (alt ≈ 2,2 vegades l'ample).
                val mides = LinearLayout.LayoutParams(ampleCasella, (ampleCasella * 2.2f).toInt())
                mides.setMargins(marge, marge, marge, marge)
                fila.addView(vista, mides)
            }
            graella.addView(fila, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun triar(fitxer: File) {
        if (!permesa()) {
            finish()
            return
        }
        val app = applicationContext
        val bloqueig = perBloqueig
        Thread {
            val ok = FonsPantalla.posar(app, fitxer, bloqueig)
            runOnUiThread {
                Toast.makeText(app, if (ok) R.string.fons_canviat else R.string.fons_error_posar, Toast.LENGTH_SHORT).show()
                if (ok) finish()
            }
        }.start()
    }

    private companion object {
        const val COLUMNES = 3

        /** Com s'anomena aquesta app a la configuració. */
        const val CLAU = "fons"
    }
}
