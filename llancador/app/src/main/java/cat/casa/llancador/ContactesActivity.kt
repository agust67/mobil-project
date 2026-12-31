package cat.casa.llancador

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Pantalla Telèfon: la llista de contactes permesos.
 *
 * Cada fila té un cercle amb la inicial, el nom i, a la dreta, un botó per
 * trucar i un per escriure (el xat encara no està fet). En un mode (nit, escola) només
 * surten els contactes dels grups que permet. Es truca directament,
 * sense passar per l'app de Telèfon, perquè no es pugui marcar cap altre número.
 *
 * A baix hi ha el botó «Proposar contacte»: la petició va als pares (HA) i,
 * mentre no la responen, el contacte surt en gris com a pendent.
 */
class ContactesActivity : AppCompatActivity() {

    private lateinit var llista: LinearLayout
    private lateinit var botoProposar: Button

    /** Contacte que s'esperava trucar mentre es demanava el permís. */
    private var contactePendent: Contacte? = null

    /** Demana el permís de trucar i, si el dona, fa la trucada pendent. */
    private val demanarPermisTrucar =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedit ->
            val contacte = contactePendent
            contactePendent = null
            if (concedit && contacte != null) {
                ferTrucada(contacte)
            } else if (!concedit) {
                Toast.makeText(this, R.string.sense_permis_trucar, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_contactes)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.contactes)) { vista, insets ->
            val barres = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            vista.setPadding(barres.left, barres.top, barres.right, barres.bottom)
            insets
        }

        llista = findViewById(R.id.llista_contactes)
        botoProposar = findViewById(R.id.boto_proposar_contacte)
        botoProposar.setOnClickListener { obrirProposarContacte() }
    }

    override fun onResume() {
        super.onResume()
        refrescar()
    }

    private fun refrescar() {
        val config = Configuracio.llegir(this)
        // En un mode (nit, escola) només surten els contactes que permet.
        mostrarContactes(Normes.contactesDisponibles(config), PeticionsContacte.pendents(this, config))
        botoProposar.visibility = if (config.peticionsUrl != null) View.VISIBLE else View.GONE
    }

    /** Crea una fila per a cada contacte permès, i una de grisa per a cada pendent. */
    private fun mostrarContactes(contactes: List<Contacte>, pendents: List<ContactePendent>) {
        llista.removeAllViews()
        if (contactes.isEmpty() && pendents.isEmpty()) {
            val avis = TextView(this)
            avis.setText(R.string.sense_contactes)
            avis.setTextColor(Color.WHITE)
            avis.textSize = 18f
            llista.addView(avis)
            return
        }
        val inflador = LayoutInflater.from(this)
        contactes.forEachIndexed { posicio, contacte ->
            val fila = inflador.inflate(R.layout.element_contacte, llista, false)

            val inicial = fila.findViewById<TextView>(R.id.inicial_contacte)
            inicial.text = contacte.nom.take(1).uppercase()
            inicial.background = cercle(COLORS_INICIALS[posicio % COLORS_INICIALS.size])

            fila.findViewById<TextView>(R.id.nom_contacte).text = contacte.nom

            val botoTrucar = fila.findViewById<ImageButton>(R.id.boto_trucar)
            botoTrucar.contentDescription = getString(R.string.boto_trucar, contacte.nom)
            botoTrucar.setOnClickListener { trucar(contacte) }

            val botoXat = fila.findViewById<ImageButton>(R.id.boto_xat)
            botoXat.contentDescription = getString(R.string.boto_xat, contacte.nom)
            botoXat.setOnClickListener {
                Toast.makeText(this, R.string.xat_no_disponible, Toast.LENGTH_SHORT).show()
            }

            llista.addView(fila)
        }
        pendents.forEach { pendent ->
            val fila = inflador.inflate(R.layout.element_contacte, llista, false)
            fila.alpha = 0.5f
            val inicial = fila.findViewById<TextView>(R.id.inicial_contacte)
            inicial.text = pendent.nom.take(1).uppercase()
            inicial.background = cercle(Color.GRAY)
            fila.findViewById<TextView>(R.id.nom_contacte).text =
                getString(R.string.contacte_pendent, pendent.nom)
            fila.findViewById<View>(R.id.boto_trucar).visibility = View.GONE
            fila.findViewById<View>(R.id.boto_xat).visibility = View.GONE
            llista.addView(fila)
        }
    }

    /** Diàleg per proposar un contacte nou: nom, número i qui és. Tot és obligatori. */
    private fun obrirProposarContacte() {
        val config = Configuracio.llegir(this)
        val url = config.peticionsUrl ?: return
        if (PeticionsContacte.pendents(this, config).size >= PeticionsContacte.MAXIM_PENDENTS) {
            Toast.makeText(
                this,
                getString(R.string.error_massa_pendents, PeticionsContacte.MAXIM_PENDENTS),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val marge = (20 * resources.displayMetrics.density).toInt()
        val campNom = EditText(this).apply {
            setHint(R.string.camp_nom)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            maxLines = 1
        }
        val campTelefon = EditText(this).apply {
            setHint(R.string.camp_telefon)
            inputType = InputType.TYPE_CLASS_PHONE
            maxLines = 1
        }
        val campDescripcio = EditText(this).apply {
            setHint(R.string.camp_descripcio)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(PeticionsContacte.MAXIM_DESCRIPCIO))
            maxLines = 1
        }
        val camps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(marge, marge / 2, marge, 0)
            addView(campNom)
            addView(campTelefon)
            addView(campDescripcio)
        }

        val dialeg = AlertDialog.Builder(this)
            .setTitle(R.string.titol_proposar_contacte)
            .setMessage(R.string.text_proposar_contacte)
            .setView(camps)
            .setPositiveButton(R.string.boto_enviar, null)
            .setNegativeButton(R.string.boto_cancelar, null)
            .create()

        // El botó Envia comprova les dades abans de tancar el diàleg.
        dialeg.setOnShowListener {
            dialeg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nom = campNom.text.toString().trim().take(30)
                val telefon = PeticionsContacte.netejarNumero(campTelefon.text.toString())
                val descripcio = campDescripcio.text.toString().trim()
                when {
                    nom.isEmpty() -> campNom.error = getString(R.string.error_nom)
                    telefon == null -> campTelefon.error = getString(R.string.error_telefon)
                    PeticionsContacte.jaExisteix(this, config, telefon) ->
                        campTelefon.error = getString(R.string.error_ja_existeix)
                    descripcio.length < 3 -> campDescripcio.error = getString(R.string.error_descripcio)
                    else -> {
                        dialeg.dismiss()
                        enviarPeticio(url, nom, telefon, descripcio)
                    }
                }
            }
        }
        dialeg.show()
    }

    private fun enviarPeticio(url: String, nom: String, telefon: String, descripcio: String) {
        PeticionsContacte.enviar(this, url, nom, telefon, descripcio) { ok ->
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (ok) R.string.peticio_enviada else R.string.peticio_error,
                    Toast.LENGTH_LONG
                ).show()
                if (!isDestroyed) refrescar()
            }
        }
    }

    /** Un cercle del color indicat, per al fons de la inicial. */
    private fun cercle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** Truca al contacte, demanant abans el permís si encara no el tenim. */
    private fun trucar(contacte: Contacte) {
        if (tePermisTrucar() ||
            AdministradorDispositiu.concedirPermis(this, Manifest.permission.CALL_PHONE)
        ) {
            ferTrucada(contacte)
        } else {
            contactePendent = contacte
            demanarPermisTrucar.launch(Manifest.permission.CALL_PHONE)
        }
    }

    private fun tePermisTrucar(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED

    /** Fa la trucada directament. Cal tenir el permís CALL_PHONE. */
    private fun ferTrucada(contacte: Contacte) {
        val intencio = Intent(Intent.ACTION_CALL, Uri.parse("tel:${contacte.telefon}"))
        try {
            startActivity(intencio)
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.sense_permis_trucar, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /** Colors per als cercles de les inicials, per torns. */
        val COLORS_INICIALS = intArrayOf(
            Color.rgb(0xE9, 0x1E, 0x63), // magenta
            Color.rgb(0x00, 0x96, 0xC7), // blau
            Color.rgb(0xF5, 0x7C, 0x00), // taronja
            Color.rgb(0x7C, 0x3A, 0xED), // lila
            Color.rgb(0x00, 0x9E, 0x73)  // verd
        )
    }
}
