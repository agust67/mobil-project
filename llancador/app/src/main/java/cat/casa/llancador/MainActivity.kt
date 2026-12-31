package cat.casa.llancador

import android.app.StatusBarManager
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDateTime

/**
 * Pantalla d'inici del mòbil, tipus iPhone.
 *
 * Fons de pantalla triat pel nen (o el fons de color, si encara no n'ha triat cap).
 * Sense rellotge gran: l'hora ja surt a la barra de dalt i a la pantalla de bloqueig.
 * Les apps permeses surten en graella de quatre columnes directament sobre el fons,
 * i a baix hi ha una barra fixa amb les 4 apps triades des de casa (HA), sense nom,
 * com el Dock de l'iPhone. «Com funciona» i «Fons» són dues apps més, que també s'activen des de HA.
 * Als modes nit i escola només queden les apps que no bloquegen. El 112 és al panell de dalt (Tile112).
 *
 * Com a Device Owner, en mostrar-se aplica les normes del mòbil i, si cal,
 * demana els papers de filtre de trucades entrants i sortints, i afegir el
 * botó 112 al panell de dalt.
 *
 * En versions de desenvolupament, a baix surt l'estat i botons de proves.
 */
class MainActivity : AppCompatActivity() {

    /** Una app de la pantalla d'inici. */
    private class App(
        val etiqueta: Int,
        val icona: Int,
        val fons: Int,
        val obrir: () -> Unit
    )

    /** Una casella de la graella: com es pinta i què fa en tocar-la. */
    private class Casella(
        val clau: String,
        val pintar: (ImageView, TextView) -> Unit,
        val obrir: () -> Unit
    )

    private lateinit var graellaApps: LinearLayout
    private lateinit var barraApps: LinearLayout
    private lateinit var textModeNit: TextView
    private lateinit var textEstat: TextView
    private lateinit var grupProves: View
    private lateinit var botoTreure: Button
    private lateinit var botoModeNit: Button
    private lateinit var llanterna: Llanterna

    /** Proves: fins quan (en mil·lisegons) el panell de proves està amagat per veure l'inici net. */
    private var provesAmagadesFins = 0L
    private val tornarAMostrarProves = Runnable { mostrarEstat() }

    /** Icona de la llanterna a la graella (per pintar-la groga quan està encesa). */
    private var iconaLlanterna: ImageView? = null

    /** Totes les apps que sap obrir el Llançador. La configuració tria quines surten. */
    private val apps: Map<String, App> by lazy {
        mapOf(
            "telefon" to App(R.string.app_telefon, R.drawable.ic_telefon, R.drawable.fons_icona_telefon) {
                startActivity(Intent(this, ContactesActivity::class.java))
            },
            "llanterna" to App(R.string.app_llanterna, R.drawable.ic_llanterna, R.drawable.fons_icona_llanterna) {
                if (!llanterna.canviar()) {
                    Toast.makeText(this, R.string.sense_llanterna, Toast.LENGTH_SHORT).show()
                }
            },
            "rellotge" to App(R.string.app_rellotge, R.drawable.ic_rellotge, R.drawable.fons_icona_rellotge) {
                obrirApp(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            },
            "calculadora" to App(R.string.app_calculadora, R.drawable.ic_calculadora, R.drawable.fons_icona_calculadora) {
                obrirApp(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
            },
            "camera" to App(R.string.app_camera, R.drawable.ic_camera, R.drawable.fons_icona_camera) {
                obrirApp(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            }
        )
    }

    /** Apps pròpies del Llançador que, si estan permeses, surten al final de la graella. */
    private val appsFinals: Map<String, App> by lazy {
        mapOf(
            "com_funciona" to App(R.string.app_com_funciona, R.drawable.ic_ajuda, R.drawable.fons_icona_ajuda) {
                startActivity(Intent(this, ComFuncionaActivity::class.java))
            },
            "fons" to App(R.string.app_fons, R.drawable.ic_fons, R.drawable.fons_icona_fons) {
                obrirFons()
            }
        )
    }

    /** Si ja hem demanat afegir el botó 112 al panell en aquesta sessió. */
    private var tile112Demanat = false

    /** Papers que demanem una vegada per sessió, per ordre, si encara no els tenim. */
    private val rolsDemanats = mutableSetOf<String>()
    private val demanarRol =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            AdministradorDispositiu.permetreCanviarRols(this, false)
            mostrarEstat()
            demanarRolsSiCal()
        }

    /**
     * Cada mig minut comprovem si ha començat o acabat algun mode (nit, escola), si s'ha
     * acabat algun temps, i si toca baixar la configuració del servidor (cada minut).
     */
    private val rellotge = Handler(Looper.getMainLooper())
    private val revisarModeNit = object : Runnable {
        override fun run() {
            // També revisa el navegador amb horari (que s'obri o es tanqui a l'hora).
            gestionarApps()
            baixarConfig()
            rellotge.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Barres del sistema transparents i amb icones clares, sobre el fons de color.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { vista, insets ->
            val barres = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            vista.setPadding(barres.left, barres.top, barres.right, barres.bottom)
            insets
        }

        graellaApps = findViewById(R.id.graella_apps)
        barraApps = findViewById(R.id.barra_apps)
        textModeNit = findViewById(R.id.text_mode_nit)
        textEstat = findViewById(R.id.text_estat)
        grupProves = findViewById(R.id.grup_proves)
        botoTreure = findViewById(R.id.boto_treure_propietari)
        botoModeNit = findViewById(R.id.boto_mode_nit)

        llanterna = Llanterna(this) { encesa -> pintarLlanterna(encesa) }

        botoTreure.setOnClickListener { deixarDeSerPropietari() }
        // Proves: amaga el panell de proves 1 o 5 minuts, per veure com queda l'inici sense.
        findViewById<View>(R.id.boto_amagar_proves).setOnClickListener { amagarProves(minuts = 1) }
        findViewById<View>(R.id.boto_amagar_proves_5).setOnClickListener { amagarProves(minuts = 5) }
        // Proves: tocar la línia d'estat baixa la configuració del servidor ara mateix.
        textEstat.setOnClickListener {
            Toast.makeText(this, R.string.baixant_config, Toast.LENGTH_SHORT).show()
            baixarConfig(forcar = true)
        }
        // Proves: cada toc passa per segons l'horari → nit → escola → cap mode → ...
        botoModeNit.setOnClickListener {
            Normes.forcat = when (Normes.forcat) {
                null -> Mode.NIT
                Mode.NIT -> Mode.ESCOLA
                Mode.ESCOLA -> Normes.CAP_MODE
                else -> null
            }
            gestionarApps()
        }

        // A la pantalla d'inici, el botó Enrere no ha de fer res.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
    }

    override fun onStart() {
        super.onStart()
        llanterna.escoltar()
        rellotge.post(revisarModeNit)
        animarEntrada()
    }

    /** Les apps de la graella pugen suaument cada vegada que es torna a l'inici (la barra de baix no es mou). */
    private fun animarEntrada() {
        val desplacament = 24 * resources.displayMetrics.density
        graellaApps.alpha = 0f
        graellaApps.translationY = desplacament
        graellaApps.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(320)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /** Proves: amaga el panell de proves una estona. */
    private fun amagarProves(minuts: Int) {
        val espera = minuts * 60_000L
        provesAmagadesFins = System.currentTimeMillis() + espera
        grupProves.visibility = View.GONE
        rellotge.removeCallbacks(tornarAMostrarProves)
        rellotge.postDelayed(tornarAMostrarProves, espera)
    }

    private fun obrirFons() {
        startActivity(Intent(this, FonsActivity::class.java))
    }

    /**
     * Si el nen ja ha triat un fons aprovat, es veu el fons de pantalla amb una ombra suau;
     * si no, el fons de color de sempre.
     */
    private fun pintarFons() {
        findViewById<View>(R.id.main).setBackgroundResource(
            if (FonsPantalla.triat(this)) R.drawable.ombra_inici else R.drawable.fons_proves
        )
    }

    override fun onStop() {
        llanterna.deixarDEscoltar()
        rellotge.removeCallbacks(revisarModeNit)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Cada vegada que es mostra l'inici, ens assegurem que les normes segueixen aplicades.
        AdministradorDispositiu.aplicarNormes(this)
        demanarRolsSiCal()
        pintarFons()
        mostrarApps()
        mostrarEstat()
        gestionarApps()
        // Revisió cada 15 minuts encara que el nen estigui en una altra app.
        Revisions.assegurarPeriodica(this)
    }

    /** Baixa la configuració del servidor si cal; si ha canviat, torna a dibuixar l'inici. */
    private fun baixarConfig(forcar: Boolean = false) {
        ServidorConfig.actualitzarSiCal(this, forcar) { canviat ->
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (canviat) gestionarApps()
                mostrarEstat()
            }
        }
    }

    /**
     * Dibuixa les apps permeses: les de la barra de baix (triades des de HA) i la resta en
     * files de quatre a la graella. En un mode (nit, escola), només les que no bloqueja.
     */
    private fun mostrarApps() {
        val config = Configuracio.llegir(this)
        val textMode = textDelMode(config)
        textModeNit.visibility = if (textMode != null) View.VISIBLE else View.GONE
        textModeNit.text = textMode

        // Apps integrades del Llançador (amb la nostra icona)...
        val caselles = mutableListOf<Casella>()
        fun integrada(clau: String, app: App) {
            caselles += Casella(clau, { icona, nom ->
                icona.setImageResource(app.icona)
                icona.setBackgroundResource(app.fons)
                nom.setText(app.etiqueta)
            }, app.obrir)
        }
        config.apps.mapNotNull { clau -> apps[clau]?.let { clau to it } }
            .filter { (clau, _) -> !Normes.appBloquejada(config, clau) }
            .forEach { (clau, app) -> integrada(clau, app) }
        // ...i les altres apps permeses des de casa (amb la seva pròpia icona), si ja hi són.
        // El navegador i els jocs: fora d'hora o sense minuts no surten; si no, diuen quants en queden.
        val temps = buildMap {
            config.joc?.let { joc ->
                val estat = TempsNavegador.estatJoc(this@MainActivity, config)
                joc.apps.forEach { put(it, estat) }
            }
            config.navegador?.let { put(it.paquet, TempsNavegador.estat(this@MainActivity, config)) }
        }
        config.appsExtra
            .filter { it.casella && !Normes.appBloquejada(config, it.paquet) }
            .filter { temps[it.paquet]?.permes != false }
            .forEach { extra ->
                val obrir = packageManager.getLaunchIntentForPackage(extra.paquet) ?: return@forEach
                val iconaApp = runCatching { packageManager.getApplicationIcon(extra.paquet) }.getOrNull()
                val etiqueta = temps[extra.paquet]?.minutsQueden
                    ?.let { getString(R.string.nom_amb_minuts, extra.nom, it) }
                    ?: extra.nom
                caselles += Casella(extra.paquet, { icona, nom ->
                    icona.setImageDrawable(iconaApp)
                    icona.background = null
                    icona.setPadding(0, 0, 0, 0)
                    nom.text = etiqueta
                    // Els minuts que queden van en una segona línia.
                    nom.maxLines = if (etiqueta.contains('\n')) 2 else 1
                    nom.gravity = android.view.Gravity.CENTER_HORIZONTAL
                }, {
                    obrirApp(obrir)
                    if (extra.paquet in temps) programarLimit()
                })
            }
        // ...i al final, «Com funciona» i «Fons», si estan permeses.
        appsFinals.filterKeys { it in config.apps && !Normes.appBloquejada(config, it) }
            .forEach { (clau, app) -> integrada(clau, app) }

        // Barra de baix: les apps triades des de HA, en el mateix ordre, si ara es poden fer servir.
        val barra = (config.barra ?: BARRA_PER_DEFECTE)
            .mapNotNull { clau -> caselles.firstOrNull { it.clau == clau } }
            .distinct()
            .take(4)

        iconaLlanterna = null
        barraApps.removeAllViews()
        barraApps.visibility = if (barra.isEmpty()) View.GONE else View.VISIBLE
        // Si n'hi ha menys de 4, es reparteixen tota l'amplada (com a l'iPhone).
        barraApps.weightSum = barra.size.coerceAtLeast(1).toFloat()
        barra.forEach { casella -> afegirCasella(casella, barraApps, ambNom = false) }

        graellaApps.removeAllViews()
        caselles.filter { it !in barra }.chunked(4).forEach { grup ->
            val fila = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 4f
            }
            grup.forEach { casella -> afegirCasella(casella, fila, ambNom = true) }
            graellaApps.addView(fila)
        }
        pintarLlanterna(llanterna.encesa)
    }

    /** «Mode escola fins a les 17:00», o null si ara no hi ha cap mode actiu. */
    private fun textDelMode(config: Configuracio): String? {
        val ara = LocalDateTime.now()
        val actius = Normes.modesActius(config, ara)
        // Si se'n solapen dos, el que acaba més tard.
        val mode = actius.maxByOrNull { it.fiSiActiu(ara) ?: ara } ?: return null
        // Forçat des de les proves, fora del seu horari: no té hora de fi.
        val fi = mode.fiSiActiu(ara) ?: return mode.nom
        return getString(R.string.mode_fins, mode.nom, fi.toLocalTime().toString())
    }

    /** En obrir una app amb minuts, programa la revisió per al moment exacte que s'acabin. */
    private fun programarLimit() {
        val app = applicationContext
        Thread { TempsNavegador.programarRevisio(app, Configuracio.llegir(app), obrintApp = true) }.start()
    }

    /** Afegeix una app (icona i, a la graella, el nom) a una fila de la graella o a la barra de baix. */
    private fun afegirCasella(casella: Casella, fila: LinearLayout, ambNom: Boolean) {
        val vista = LayoutInflater.from(this).inflate(R.layout.element_app, fila, false)
        val icona = vista.findViewById<ImageView>(R.id.icona_app)
        val nom = vista.findViewById<TextView>(R.id.nom_app)
        casella.pintar(icona, nom)
        if (!ambNom) {
            // A la barra no hi ha nom, però el lector de pantalla l'ha de poder dir.
            vista.contentDescription = nom.text
            nom.visibility = View.GONE
        }
        vista.setOnClickListener { casella.obrir() }
        vista.setOnTouchListener(::encongir)
        if (casella.clau == "llanterna") iconaLlanterna = icona
        fila.addView(vista, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    /**
     * Amaga les apps no permeses, torna a mostrar les permeses i instal·la les que
     * falten. Es fa en un fil de fons perquè pot trigar una mica.
     */
    private fun gestionarApps() {
        val app = applicationContext
        Thread {
            val config = Configuracio.llegir(app)
            AppsGestionades.aplicar(app, config)
            InstalladorApps.revisar(app, config)
            VpnObligatoria.aplicar(app, config)
            TempsNavegador.programarRevisio(app, config)
            runOnUiThread {
                if (!isDestroyed) {
                    mostrarApps()
                    mostrarEstat()
                }
            }
        }.start()
    }

    /** En prémer una app, la icona s'encongeix una mica i torna a la mida en deixar-la anar. */
    @Suppress("ClickableViewAccessibility")
    private fun encongir(vista: View, event: MotionEvent): Boolean {
        val escala = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> 0.9f
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1f
            else -> return false
        }
        vista.animate().scaleX(escala).scaleY(escala).setDuration(110).start()
        return false
    }

    /** Obre una app del sistema (rellotge, calculadora, càmera) o una app permesa. */
    private fun obrirApp(intencio: Intent) {
        try {
            startActivity(intencio)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.app_no_disponible, Toast.LENGTH_SHORT).show()
        }
    }

    /** Icona de la llanterna: groga si està encesa, grisa si està apagada. */
    private fun pintarLlanterna(encesa: Boolean) {
        iconaLlanterna?.setBackgroundResource(
            if (encesa) R.drawable.fons_icona_llanterna_encesa else R.drawable.fons_icona_llanterna
        )
    }

    /**
     * Si som Device Owner i ens falta algun paper (filtre d'entrants, control de
     * sortints), el demanem. Surt un diàleg del sistema que cal acceptar una vegada.
     */
    private fun demanarRolsSiCal() {
        if (!AdministradorDispositiu.somPropietaris(this)) return
        val rols = getSystemService(RoleManager::class.java)
        val pendent = ROLS.firstOrNull {
            it !in rolsDemanats && rols.isRoleAvailable(it) && !rols.isRoleHeld(it)
        }
        if (pendent == null) {
            demanarTile112SiCal()
            return
        }
        rolsDemanats.add(pendent)
        AdministradorDispositiu.permetreCanviarRols(this, true)
        demanarRol.launch(rols.createRequestRoleIntent(pendent))
    }

    /**
     * Demana al sistema afegir el botó 112 al panell de dalt. Si ja hi és, no surt res.
     * Ho demanem una vegada per sessió fins que s'accepti.
     */
    private fun demanarTile112SiCal() {
        if (tile112Demanat || tile112Afegit()) return
        tile112Demanat = true
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, Tile112::class.java),
            getString(R.string.tile_112),
            Icon.createWithResource(this, R.drawable.ic_emergencia),
            mainExecutor
        ) { resultat ->
            if (resultat == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                resultat == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) {
                preferencies().edit().putBoolean(CLAU_TILE_112, true).apply()
            }
        }
    }

    private fun preferencies() = getSharedPreferences("llancador", MODE_PRIVATE)

    private fun tile112Afegit(): Boolean = preferencies().getBoolean(CLAU_TILE_112, false)

    private fun tenimRol(rol: String): Boolean =
        getSystemService(RoleManager::class.java).isRoleHeld(rol)

    /** En versions de desenvolupament, escriu l'estat i mostra els botons de proves. */
    private fun mostrarEstat() {
        if (!AdministradorDispositiu.esVersioDesenvolupament(this)) {
            grupProves.visibility = View.GONE
            return
        }
        if (System.currentTimeMillis() < provesAmagadesFins) {
            grupProves.visibility = View.GONE
            return
        }
        grupProves.visibility = View.VISIBLE
        val somPropietaris = AdministradorDispositiu.somPropietaris(this)
        textEstat.text = getString(
            R.string.estat_proves,
            getString(if (somPropietaris) R.string.estat_propietari_si else R.string.estat_propietari_no),
            getString(
                if (tenimRol(RoleManager.ROLE_CALL_SCREENING)) R.string.estat_filtre_si
                else R.string.estat_filtre_no
            ),
            getString(
                if (tenimRol(RoleManager.ROLE_CALL_REDIRECTION)) R.string.estat_sortints_si
                else R.string.estat_sortints_no
            ),
            ServidorConfig.estat(this),
            AppsGestionades.quantesAmagades(this),
            getString(if (VpnObligatoria.activa(this)) R.string.estat_vpn_si else R.string.estat_vpn_no),
            estatNavegador() + "\n" + estatJoc()
        )
        botoTreure.visibility = if (somPropietaris) View.VISIBLE else View.GONE
        botoModeNit.setText(
            when (Normes.forcat) {
                null -> R.string.boto_mode_horari
                Mode.NIT -> R.string.boto_mode_nit_forcat
                Mode.ESCOLA -> R.string.boto_mode_escola_forcat
                else -> R.string.boto_mode_cap_forcat
            }
        )
    }

    /** Proves: minuts usats del navegador, si es pot fer servir ara i si està amagat. */
    private fun estatNavegador(): String {
        val config = Configuracio.llegir(this)
        val navegador = config.navegador ?: return "Navegador: sense horari"
        val franja = TempsNavegador.franjaAvui(navegador)
        val estat = TempsNavegador.estat(this, config)
        val amagat = runCatching {
            getSystemService(DevicePolicyManager::class.java)
                .isApplicationHidden(AdministradorDispositiu.component(this), navegador.paquet)
        }.getOrDefault(false)
        return getString(
            R.string.estat_navegador,
            TempsNavegador.minutsUsatsAvui(this, navegador.paquet)?.toString() ?: "?",
            franja?.minuts?.toString() ?: "0",
            if (estat.permes) "permès" else "bloquejat",
            if (amagat) "amagat" else "visible"
        )
    }

    /** Proves: minuts de joc fets avui entre totes les apps de joc. */
    private fun estatJoc(): String {
        val config = Configuracio.llegir(this)
        val joc = config.joc ?: return getString(R.string.estat_joc_cap)
        return getString(
            R.string.estat_joc,
            TempsNavegador.minutsJocAvui(this, joc)?.toString() ?: "?",
            TempsNavegador.minutsJocPermesos(joc),
            joc.apps.size
        )
    }

    /** Només per a proves: desfà les normes i deixa de ser Device Owner sense resetejar el mòbil. */
    @Suppress("DEPRECATION")
    private fun deixarDeSerPropietari() {
        AdministradorDispositiu.treureNormes(this)
        getSystemService(DevicePolicyManager::class.java).clearDeviceOwnerApp(packageName)
        mostrarEstat()
    }

    private companion object {
        val ROLS = listOf(RoleManager.ROLE_CALL_SCREENING, RoleManager.ROLE_CALL_REDIRECTION)
        const val CLAU_TILE_112 = "tile_112_afegit"

        /** Barra de baix si HA encara no n'envia cap: Telèfon, Xat, Càmera i Llanterna. */
        val BARRA_PER_DEFECTE = listOf("telefon", "chat.fluffy.fluffychat", "camera", "llanterna")
    }
}
