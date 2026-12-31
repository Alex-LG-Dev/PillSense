package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** T130: cuál es la próxima toma de hoy. */
public class CalculadoraProximaTomaTest {

    private static final Set<String> NINGUNA = Collections.emptySet();

    private static Toma toma(String id, int cajon, String hora, String limite) {
        return new Toma(id, "med_" + id, "Med " + id, cajon, hora, limite);
    }

    private static String ids(CalculadoraProximaToma.Proxima proxima) {
        StringBuilder ids = new StringBuilder();
        for (Toma t : proxima.getTomas()) ids.append(t.getId());
        return ids.toString();
    }

    private final List<Toma> dia = Arrays.asList(
            toma("c", 3, "17:00", "18:00"),
            toma("a", 1, "08:00", "09:00"),
            toma("b", 2, "14:00", "15:00"));

    @Test
    public void eligeLaMasTempranaAunqueVenganDesordenadas() {
        CalculadoraProximaToma.Proxima p = CalculadoraProximaToma.calcular(dia, NINGUNA, "07:00");
        assertEquals("a", ids(p));
        assertEquals("08:00", p.getHora());
        assertEquals(1, p.getCajon());
        assertEquals("Med a", p.getTomas().get(0).getNombreMedicamento());
        assertFalse(p.yaEsLaHora());
    }

    @Test
    public void sigueSiendoLaProximaHastaSuLimite() {
        assertTrue(CalculadoraProximaToma.calcular(dia, NINGUNA, "08:00").yaEsLaHora());
        assertEquals("a", ids(CalculadoraProximaToma.calcular(dia, NINGUNA, "08:59")));
        // En el minuto del límite ya está cerrada, como en Hoy y en la pasarela
        assertEquals("b", ids(CalculadoraProximaToma.calcular(dia, NINGUNA, "09:00")));
    }

    @Test
    public void saltaLasQueYaTienenRegistro() {
        Set<String> cerradas = new HashSet<>(Arrays.asList("a", "b"));
        assertEquals("c", ids(CalculadoraProximaToma.calcular(dia, cerradas, "07:00")));
    }

    @Test
    public void noProponeLasDeManana() {
        assertNull(CalculadoraProximaToma.calcular(dia, NINGUNA, "18:00"));
        assertNull(CalculadoraProximaToma.calcular(dia, new HashSet<>(Arrays.asList("a", "b", "c")), "07:00"));
        assertNull(CalculadoraProximaToma.calcular(Collections.emptyList(), NINGUNA, "07:00"));
    }

    @Test
    public void juntaLasDeLaMismaHoraYCajon() {
        List<Toma> tomas = Arrays.asList(
                toma("x", 1, "08:00", "09:00"),
                toma("otroCajon", 2, "08:00", "09:00"),
                toma("y", 1, "08:00", "10:00"),
                toma("otraHora", 1, "08:30", "09:00"));
        assertEquals("xy", ids(CalculadoraProximaToma.calcular(tomas, NINGUNA, "07:00")));
        // Si una ya está tomada, queda la otra
        assertEquals("y", ids(CalculadoraProximaToma.calcular(tomas, Collections.singleton("x"), "07:00")));
    }

    @Test
    public void sinLimiteSoloCuentaHastaSuMinuto() {
        for (String limite : new String[]{null, "", "9:00", "25:00"}) {
            List<Toma> tomas = Collections.singletonList(toma("a", 1, "08:00", limite));
            assertEquals("a", ids(CalculadoraProximaToma.calcular(tomas, NINGUNA, "08:00")));
            assertNull(CalculadoraProximaToma.calcular(tomas, NINGUNA, "08:01"));
        }
    }

    @Test
    public void ignoraTomasSinHoraValida() {
        List<Toma> tomas = Arrays.asList(null, toma("a", 1, null, "09:00"),
                toma("b", 1, "", "09:00"), toma("c", 1, "8:00", "09:00"), toma("d", 1, "24:00", null));
        assertNull(CalculadoraProximaToma.calcular(tomas, NINGUNA, "07:00"));
        assertNull(CalculadoraProximaToma.calcular(dia, NINGUNA, "mal"));
    }

    @Test
    public void noCambiaLaListaQueRecibe() {
        CalculadoraProximaToma.calcular(dia, NINGUNA, "07:00");
        assertEquals("c", dia.get(0).getId());
    }

    @Test
    public void proximoCambioEsLaHoraOElCierre() {
        assertEquals(8 * 60, CalculadoraProximaToma.minutoProximoCambio(dia, NINGUNA, "07:00"));
        assertEquals(9 * 60, CalculadoraProximaToma.minutoProximoCambio(dia, NINGUNA, "08:00"));
        assertEquals(14 * 60, CalculadoraProximaToma.minutoProximoCambio(dia, NINGUNA, "09:00"));
        assertEquals(-1, CalculadoraProximaToma.minutoProximoCambio(dia, NINGUNA, "18:00"));
    }

    @Test
    public void proximoCambioConTomasSolapadasYAlFinalDelDia() {
        List<Toma> solapadas = Arrays.asList(toma("a", 1, "08:00", "10:00"), toma("b", 1, "08:30", "09:00"));
        assertEquals(8 * 60 + 30, CalculadoraProximaToma.minutoProximoCambio(solapadas, NINGUNA, "08:10"));
        // A las 23:59 sin límite se cierra a medianoche: de eso se encarga el cambio de día
        assertEquals(-1, CalculadoraProximaToma.minutoProximoCambio(
                Collections.singletonList(toma("a", 4, "23:59", null)), NINGUNA, "23:59"));
    }
}
