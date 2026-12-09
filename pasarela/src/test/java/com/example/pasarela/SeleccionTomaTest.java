package com.example.pasarela;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** T082: qué tomas se marcan al abrir la tapa de un cajón. */
public class SeleccionTomaTest {

    private static final List<String> NINGUNA = Collections.emptyList();

    private static SeleccionToma.Candidata toma(String id, Integer cajon, String hora,
                                                String limite, String estado) {
        return new SeleccionToma.Candidata(id, cajon, hora, limite, estado);
    }

    private static LocalTime t(String hora) {
        return LocalTime.parse(hora);
    }

    private static List<String> ids(String... ids) {
        return Arrays.asList(ids);
    }

    @Test
    public void marcaLaTomaDeEseCajonDentroDeSuFranja() {
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("a", 1, "09:00", "10:00", null),
                toma("b", 2, "09:00", "10:00", null));
        assertEquals(ids("a"), SeleccionToma.elegir(tomas, 1, t("09:15")));
        assertEquals(ids("b"), SeleccionToma.elegir(tomas, 2, t("09:15")));
    }

    @Test
    public void variasPastillasALaMismaHoraSonUnaSolaToma() {
        // "Si hay 2 a las 10 y una a las 11 son dos tomas"
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("omeprazol10", 1, "10:00", "11:30", null),
                toma("ibuprofeno10", 1, "10:00", "11:30", null),
                toma("paracetamol11", 1, "11:00", "11:45", null));
        assertEquals(ids("ibuprofeno10", "omeprazol10"), SeleccionToma.elegir(tomas, 1, t("10:20")));
    }

    @Test
    public void horasDistintasConFranjasSolapadasNoSeJuntan() {
        // A las 11:10 están en su franja las de las 10 y la de las 11: solo se marca una toma
        // (la de hora más cercana, como antes); la otra hora no se toca
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("omeprazol10", 1, "10:00", "11:30", null),
                toma("ibuprofeno10", 1, "10:00", "11:30", null),
                toma("paracetamol11", 1, "11:00", "11:45", null));
        assertEquals(ids("paracetamol11"), SeleccionToma.elegir(tomas, 1, t("11:10")));
    }

    @Test
    public void laMismaHoraEnOtroCajonNoSeMarca() {
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("cajon1", 1, "10:00", "11:00", null),
                toma("cajon2", 2, "10:00", "11:00", null));
        assertEquals(ids("cajon1"), SeleccionToma.elegir(tomas, 1, t("10:05")));
    }

    @Test
    public void dentroDelGrupoSoloLasQueSiguenEnSuFranja() {
        // Misma hora, límites distintos: a las 10:45 la de límite 10:30 ya está olvidada
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("corta", 1, "10:00", "10:30", null),
                toma("larga", 1, "10:00", "11:00", null));
        assertEquals(ids("larga"), SeleccionToma.elegir(tomas, 1, t("10:45")));
    }

    @Test
    public void dentroDelGrupoNoSeVuelveAMarcarLaYaTomada() {
        // Una ya se marcó desde la App: solo queda la otra, y su horaReal no se toca
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("yaTomada", 1, "10:00", "11:00", SeleccionToma.TOMADA),
                toma("pendiente", 1, "10:00", "11:00", null));
        assertEquals(ids("pendiente"), SeleccionToma.elegir(tomas, 1, t("10:10")));
    }

    @Test
    public void noMarcaUnaTomaFuturaAntesDeSuHora() {
        List<SeleccionToma.Candidata> tomas = Collections.singletonList(toma("a", 1, "09:00", "10:00", null));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("08:59:59")));
    }

    @Test
    public void laHoraExactaYaCuenta() {
        List<SeleccionToma.Candidata> tomas = Collections.singletonList(toma("a", 1, "09:00", "10:00", null));
        assertEquals(ids("a"), SeleccionToma.elegir(tomas, 1, t("09:00")));
    }

    @Test
    public void desdeLaHoraLimiteYaNoSeMarca() {
        List<SeleccionToma.Candidata> tomas = Collections.singletonList(toma("a", 1, "09:00", "10:00", null));
        assertEquals(ids("a"), SeleccionToma.elegir(tomas, 1, t("09:59:59")));   // se compara por minutos
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("10:00")));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("15:00")));
    }

    @Test
    public void noTocaOtrosCajones() {
        List<SeleccionToma.Candidata> tomas = Collections.singletonList(toma("a", 2, "09:00", "10:00", null));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("09:15")));
    }

    @Test
    public void segundaAperturaNoMarcaLaSiguienteTomaDelCajon() {
        // Antes se elegía la más cercana aunque fuera futura: abrir otra vez a las 09:05
        // marcaba la de las 11:30. Ahora no se marca nada.
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("manana", 1, "09:00", "10:00", SeleccionToma.TOMADA),
                toma("tarde", 1, "11:30", "11:59", null));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("09:05")));
    }

    @Test
    public void noCambiaUnaTomaOlvidada() {
        List<SeleccionToma.Candidata> tomas = Collections.singletonList(
                toma("a", 1, "09:00", "10:00", SeleccionToma.OLVIDADA));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("09:30")));
    }

    @Test
    public void sinHoraLimiteValidaNoSeMarca() {
        List<SeleccionToma.Candidata> tomas = Arrays.asList(
                toma("sinLimite", 1, "09:00", null, null),
                toma("limiteMal", 1, "09:00", "9h", null),
                toma("limiteAntes", 1, "09:00", "08:00", null),
                toma("sinHora", 1, null, "10:00", null),
                toma("horaMal", 1, "nueve", "10:00", null),
                toma("sinCajon", null, "09:00", "10:00", null));
        assertEquals(NINGUNA, SeleccionToma.elegir(tomas, 1, t("09:30")));
    }

    @Test
    public void registroCerradoSoloTomadaUOlvidada() {
        assertTrue(SeleccionToma.registroCerrado("tomada"));
        assertTrue(SeleccionToma.registroCerrado("olvidada"));
        assertFalse(SeleccionToma.registroCerrado(null));
        assertFalse(SeleccionToma.registroCerrado("pendiente"));
    }
}
