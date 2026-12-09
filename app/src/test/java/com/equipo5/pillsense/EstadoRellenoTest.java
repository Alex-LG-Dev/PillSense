package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** T105: lo que muestra la App del modo relleno (con la hora del servidor que pasa el test). */
public class EstadoRellenoTest {

    private static final String PACIENTE = "uidPaciente";
    private static final long INICIO = 1_765_290_000_000L;
    private static final long MIN = 60_000L;

    private static EstadoRelleno.Tipo calcular(Boolean activo, Long fin, Long sesionPesada,
                                               Long cajones, long ahora) {
        return EstadoRelleno.calcular(activo, INICIO, PACIENTE, PACIENTE, fin, sesionPesada, cajones, ahora);
    }

    @Test
    public void sinDatosEsInactivo() {
        assertEquals(EstadoRelleno.Tipo.INACTIVO,
                EstadoRelleno.calcular(null, null, null, PACIENTE, null, null, null, INICIO));
        assertEquals(EstadoRelleno.Tipo.INACTIVO,
                EstadoRelleno.calcular(true, null, PACIENTE, PACIENTE, null, null, null, INICIO));
    }

    @Test
    public void elRellenoDeOtroPacienteNoSeMuestra() {
        assertEquals(EstadoRelleno.Tipo.INACTIVO,
                EstadoRelleno.calcular(true, INICIO, "otro", PACIENTE, null, null, null, INICIO + MIN));
        assertEquals(EstadoRelleno.Tipo.INACTIVO,
                EstadoRelleno.calcular(true, INICIO, PACIENTE, null, null, null, null, INICIO + MIN));
    }

    @Test
    public void activoDuranteDiezMinutos() {
        assertEquals(EstadoRelleno.Tipo.ACTIVO, calcular(true, null, null, null, INICIO));
        assertEquals(EstadoRelleno.Tipo.ACTIVO, calcular(true, null, null, null, INICIO + 10 * MIN - 1));
        // A los 10 minutos ya no se muestra activo aunque la pasarela aún no lo haya guardado
        assertEquals(EstadoRelleno.Tipo.PESANDO, calcular(true, null, null, null, INICIO + 10 * MIN));
    }

    @Test
    public void alTerminarSeEsperaElPeso() {
        long fin = INICIO + 4 * MIN;
        assertEquals(EstadoRelleno.Tipo.PESANDO, calcular(false, fin, null, null, fin + MIN));
        assertEquals(EstadoRelleno.Tipo.SIN_PESOS,
                calcular(false, fin, null, null, fin + EstadoRelleno.ESPERA_PESAJE_MS));
    }

    @Test
    public void conElPesajeApuntado() {
        long fin = INICIO + 4 * MIN;
        assertEquals(EstadoRelleno.Tipo.STOCK_ACTUALIZADO, calcular(false, fin, INICIO, 4L, fin + MIN));
        assertEquals(EstadoRelleno.Tipo.SIN_PESOS, calcular(false, fin, INICIO, 0L, fin + MIN));
        // Un pesaje de otro relleno no cuenta para este
        assertEquals(EstadoRelleno.Tipo.PESANDO, calcular(false, fin, INICIO - MIN, 4L, fin + MIN));
    }

    @Test
    public void tiempoRestante() {
        assertEquals(10 * MIN, EstadoRelleno.restante(INICIO, INICIO));
        assertEquals(0, EstadoRelleno.restante(INICIO, INICIO + 11 * MIN));
        assertEquals("10:00", EstadoRelleno.textoRestante(10 * MIN));
        assertEquals("09:05", EstadoRelleno.textoRestante(9 * MIN + 5000));
        assertEquals("00:01", EstadoRelleno.textoRestante(1));
        assertEquals("00:00", EstadoRelleno.textoRestante(0));
    }

    @Test
    public void textos() {
        assertNull(EstadoRelleno.textoUltimoRelleno(EstadoRelleno.Tipo.INACTIVO, "09/12 10:00", null));
        assertNull(EstadoRelleno.textoUltimoRelleno(EstadoRelleno.Tipo.ACTIVO, "09/12 10:00", null));
        assertEquals("Último relleno: 09/12 10:00. Stock actualizado en 4 de 4 cajones.",
                EstadoRelleno.textoUltimoRelleno(EstadoRelleno.Tipo.STOCK_ACTUALIZADO, "09/12 10:00", 4L));
        assertEquals("Último relleno: 09/12 10:00. Stock actualizado en 1 de 4 cajones.",
                EstadoRelleno.textoUltimoRelleno(EstadoRelleno.Tipo.STOCK_ACTUALIZADO, "09/12 10:00", 1L));
        assertTrue(EstadoRelleno.textoUltimoRelleno(EstadoRelleno.Tipo.SIN_PESOS, "09/12 10:00", 0L)
                .contains("el stock no ha cambiado"));
    }
}
