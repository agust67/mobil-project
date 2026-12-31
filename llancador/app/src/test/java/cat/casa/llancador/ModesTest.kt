package cat.casa.llancador

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Horaris dels modes, apps bloquejades i contactes disponibles. (4/1/2027 = dilluns.) */
class ModesTest {

    private fun a(text: String) = LocalDateTime.parse(text)

    private fun config(senseFins: String = "") = Configuracio.desdeJson(
        """
        {
          "contactes": [
            {"nom": "Mare", "telefon": "+34600000001", "grup": "propera"},
            {"nom": "Avi", "telefon": "+34600000002", "grup": "familia"},
            {"nom": "Marc", "telefon": "+34600000003", "grup": "amics"}
          ],
          "apps": ["telefon", "llanterna", "rellotge", "calculadora"],
          "apps_extra": [{"paquet": "joc.a", "nom": "A"}, {"paquet": "xat", "nom": "Xat"}],
          "modes": [
            {"id": "nit", "nom": "Mode nit",
             "franges": {"1": {"inici": "21:00", "fi": "07:00"}, "5": {"inici": "23:30", "fi": "09:00"},
                         "6": {"inici": "00:30", "fi": "10:00"}},
             "apps_bloquejades": ["joc.a", "calculadora", "telefon"], "grups_permesos": ["propera", "familia"]},
            {"id": "escola", "nom": "Mode escola", "franges": {"1": {"inici": "08:00", "fi": "17:00"}},
             "apps_bloquejades": ["joc.a", "xat"], "grups_permesos": ["propera"]$senseFins}
          ],
          "joc": {"apps": ["joc.a"], "feiners": 30, "cap_setmana": 60}
        }
        """
    )

    private fun ids(quan: String, c: Configuracio = config()) = Normes.modesActius(c, a(quan)).map { it.id }

    @After
    fun treureForcat() {
        Normes.forcat = null
    }

    @Test
    fun laNitPassaPerMitjanitIEsDelDiaQueComenca() {
        assertEquals(emptyList<String>(), ids("2027-01-04T20:59"))
        assertEquals(listOf("nit"), ids("2027-01-04T21:00"))
        assertEquals(listOf("nit"), ids("2027-01-05T06:59"))
        assertEquals(emptyList<String>(), ids("2027-01-05T07:00"))
        // Dimarts no té mode nit.
        assertEquals(emptyList<String>(), ids("2027-01-05T23:00"))
    }

    @Test
    fun unaNitQueComencaDespresDeMitjanitEsLaDeLEndema() {
        // Divendres 23:30 → dissabte 9:00; la de dissabte comença diumenge a les 00:30.
        assertEquals(listOf("nit"), ids("2027-01-09T00:15"))
        assertEquals(emptyList<String>(), ids("2027-01-09T09:30"))
        assertEquals(emptyList<String>(), ids("2027-01-10T00:15"))
        assertEquals(listOf("nit"), ids("2027-01-10T09:59"))
        assertEquals(emptyList<String>(), ids("2027-01-10T10:00"))
    }

    @Test
    fun escolaNomesFamiliaPropera() {
        val c = config()
        val classe = a("2027-01-04T10:00")
        assertEquals(listOf("Mare"), Normes.contactesDisponibles(c, classe).map { it.nom })
        assertTrue(Normes.appBloquejada(c, "xat", classe))
        assertFalse(Normes.appBloquejada(c, "calculadora", classe))
        assertEquals(3, Normes.contactesDisponibles(c, a("2027-01-04T18:00")).size)
        assertEquals(2, Normes.contactesDisponibles(c, a("2027-01-04T22:00")).size)
    }

    @Test
    fun elTelefonNoEsBloquejaMai() {
        assertFalse(Normes.appBloquejada(config(), "telefon", a("2027-01-04T22:00")))
    }

    @Test
    fun laLlanternaIElsFonsEsPodenBloquejar() {
        val c = Configuracio.desdeJson(
            """
            {"apps": ["telefon", "llanterna", "fons"], "modes": [
              {"id": "escola", "nom": "Mode escola", "franges": {"1": {"inici": "08:00", "fi": "17:00"}},
               "apps_bloquejades": ["llanterna", "fons"], "grups_permesos": ["propera"]}]}
            """
        )
        for (app in listOf("llanterna", "fons")) {
            assertTrue(Normes.appBloquejada(c, app, a("2027-01-04T10:00")))
            assertFalse(Normes.appBloquejada(c, app, a("2027-01-04T18:00")))
        }
    }

    @Test
    fun festiusSenseEscolaPeroAmbNit() {
        val c = config(""", "sense_fins": "2027-01-04"""")
        assertEquals(emptyList<String>(), ids("2027-01-04T10:00", c))
        assertEquals(listOf("nit"), ids("2027-01-04T22:00", c))
        assertEquals(listOf("escola"), ids("2027-01-11T10:00", c))
    }

    @Test
    fun properCanvi() {
        val c = config()
        assertEquals(a("2027-01-04T08:00"), c.modes[1].properCanvi(a("2027-01-04T07:00")))
        assertEquals(a("2027-01-04T17:00"), c.modes[1].properCanvi(a("2027-01-04T08:00")))
        assertEquals(a("2027-01-11T08:00"), c.modes[1].properCanvi(a("2027-01-04T17:00")))
        assertEquals(a("2027-01-05T07:00"), c.modes[0].fiSiActiu(a("2027-01-04T23:00")))
    }

    @Test
    fun forcarUnMode() {
        Normes.forcat = Mode.ESCOLA
        assertEquals(listOf("escola"), ids("2027-01-05T12:00"))
        Normes.forcat = Normes.CAP_MODE
        assertEquals(emptyList<String>(), ids("2027-01-04T22:00"))
    }

    @Test
    fun configuracioAntigaAmbUnSolModeNit() {
        val c = Configuracio.desdeJson(
            """
            {"contactes": [{"nom": "Avi", "telefon": "+34600000002", "grup": "familia"}],
             "apps": ["telefon", "rellotge", "camera"], "apps_nit": ["telefon", "rellotge"],
             "apps_extra": [{"paquet": "m", "nom": "M", "nit": true}, {"paquet": "x", "nom": "X"}],
             "mode_nit": {"inici": "21:00", "fi": "07:00", "grups_permesos": ["familia"]}}
            """
        )
        assertEquals(setOf("x", "camera", "calculadora"), c.modes.single().appsBloquejades)
        assertEquals(listOf("nit"), ids("2027-01-06T22:00", c))
        assertNull(c.joc)
    }

    @Test
    fun tempsDeJocSegonsElDia() {
        val joc = config().joc!!
        assertEquals(30, TempsNavegador.minutsJocPermesos(joc, a("2027-01-08T10:00").toLocalDate()))
        assertEquals(60, TempsNavegador.minutsJocPermesos(joc, a("2027-01-09T10:00").toLocalDate()))
    }
}
