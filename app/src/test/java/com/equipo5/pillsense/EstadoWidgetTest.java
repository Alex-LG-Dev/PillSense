package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** T130: qué enseña el widget y, sobre todo, cuándo NO enseña datos de un paciente. */
public class EstadoWidgetTest {

    private static final long AHORA = 1_000_000_000L;
    private static final String HOY = "2026-12-31";
    private static final List<Toma> TOMAS = Collections.singletonList(
            new Toma("t1", "m1", "Paracetamol", 2, "14:00", "15:00"));

    private static EstadoWidget.Datos datos(String sesion, String paciente, String fecha, long momento,
                                            List<Toma> tomas, Set<String> cerradas) {
        return new EstadoWidget.Datos(sesion, paciente, null, fecha, momento, tomas, cerradas);
    }

    private static EstadoWidget.Datos deHoy(String sesion, String paciente) {
        return datos(sesion, paciente, HOY, AHORA, TOMAS, Collections.emptySet());
    }

    private static EstadoWidget calcular(String sesion, String elegido, EstadoWidget.Datos datos) {
        return EstadoWidget.calcular(sesion, elegido, datos, EstadoWidget.Lectura.BIEN, HOY, "13:00", AHORA);
    }

    @Test
    public void ensenaLaTomaDelPacienteYLaDelCuidador() {
        assertEquals(EstadoWidget.Tipo.TOMA, calcular("ana", null, deHoy("ana", "ana")).tipo);
        EstadoWidget cuidador = calcular("cuid", "ana", deHoy("cuid", "ana"));
        assertEquals(EstadoWidget.Tipo.TOMA, cuidador.tipo);
        assertEquals(2, cuidador.proxima.getCajon());
    }

    @Test
    public void sinSesionNuncaEnsenaDatos() {
        EstadoWidget estado = calcular(null, "ana", deHoy("cuid", "ana"));
        assertEquals(EstadoWidget.Tipo.SIN_SESION, estado.tipo);
        assertNull(estado.proxima);
    }

    @Test
    public void datosDeOtraCuentaNoSirven() {
        assertEquals(EstadoWidget.Tipo.CARGANDO, calcular("luis", null, deHoy("ana", "ana")).tipo);
        assertEquals(EstadoWidget.Tipo.CARGANDO, calcular("luis", "ana", deHoy("cuid", "ana")).tipo);
    }

    @Test
    public void datosDeOtroPacienteNoSirven() {
        assertEquals(EstadoWidget.Tipo.CARGANDO, calcular("cuid", "luis", deHoy("cuid", "ana")).tipo);
        assertEquals(EstadoWidget.Tipo.CARGANDO, calcular("cuid", null, deHoy("cuid", "ana")).tipo);
    }

    @Test
    public void elPacienteSiempreLeeSusPropiasTomas() {
        // Aunque en el móvil quedara elegido un paciente de una sesión de cuidador anterior
        assertEquals("ana", EstadoWidget.pacienteALeer("ana", "paciente", "viejo"));
        assertEquals("luis", EstadoWidget.pacienteALeer("cuid", "cuidador", "luis"));
        assertNull(EstadoWidget.pacienteALeer("cuid", "cuidador", null));
        assertNull(EstadoWidget.pacienteALeer("cuid", null, null));
    }

    @Test
    public void cuidadorSinPaciente() {
        assertEquals(EstadoWidget.Tipo.SIN_PACIENTE,
                EstadoWidget.calcular("cuid", null, null, EstadoWidget.Lectura.SIN_PACIENTE, HOY, "13:00", AHORA).tipo);
        // Si acaba de elegir uno, se está cargando
        assertEquals(EstadoWidget.Tipo.CARGANDO,
                EstadoWidget.calcular("cuid", "ana", null, EstadoWidget.Lectura.SIN_PACIENTE, HOY, "13:00", AHORA).tipo);
    }

    @Test
    public void datosDeAyerNoSeEnsenan() {
        EstadoWidget estado = calcular("ana", null,
                datos("ana", "ana", "2026-12-30", AHORA - 1000, TOMAS, Collections.emptySet()));
        assertEquals(EstadoWidget.Tipo.SIN_DATOS, estado.tipo);
        assertNull(estado.proxima);
        assertTrue(estado.desactualizado);
    }

    @Test
    public void avisaSiNoHayConexionOSonViejos() {
        EstadoWidget sinRed = EstadoWidget.calcular("ana", null, deHoy("ana", "ana"),
                EstadoWidget.Lectura.SIN_CONEXION, HOY, "13:00", AHORA + 1000);
        assertEquals(EstadoWidget.Tipo.TOMA, sinRed.tipo);
        assertTrue(sinRed.sinConexion);
        assertFalse(sinRed.desactualizado);

        long max = EstadoWidget.MAX_SIN_ACTUALIZAR_MS;
        assertFalse(conEdad(max - 1).desactualizado);
        assertTrue(conEdad(max).desactualizado);
        // Han atrasado el reloj: no sabemos la edad real
        assertTrue(conEdad(-1).desactualizado);

        assertEquals(EstadoWidget.Tipo.SIN_DATOS,
                EstadoWidget.calcular("ana", null, null, EstadoWidget.Lectura.SIN_CONEXION, HOY, "13:00", AHORA).tipo);
    }

    @Test
    public void sinAccesoYErrorNoSeDisfrazanDeSinConexion() {
        EstadoWidget sinAcceso = EstadoWidget.calcular("cuid", "ana", null,
                EstadoWidget.Lectura.SIN_ACCESO, HOY, "13:00", AHORA);
        assertEquals(EstadoWidget.Tipo.SIN_ACCESO, sinAcceso.tipo);
        assertFalse(sinAcceso.sinConexion);

        EstadoWidget error = EstadoWidget.calcular("ana", null, deHoy("ana", "ana"),
                EstadoWidget.Lectura.ERROR, HOY, "13:00", AHORA);
        assertEquals(EstadoWidget.Tipo.TOMA, error.tipo);
        assertFalse(error.sinConexion);
        assertTrue(error.desactualizado);
    }

    private static EstadoWidget conEdad(long ms) {
        return EstadoWidget.calcular("ana", null, deHoy("ana", "ana"),
                EstadoWidget.Lectura.BIEN, HOY, "13:00", AHORA + ms);
    }

    @Test
    public void distingueNoTenerTomasDeHaberTerminado() {
        assertEquals(EstadoWidget.Tipo.SIN_TOMAS, calcular("ana", null,
                datos("ana", "ana", HOY, AHORA, Collections.emptyList(), Collections.emptySet())).tipo);
        assertEquals(EstadoWidget.Tipo.TERMINADO, calcular("ana", null,
                datos("ana", "ana", HOY, AHORA, TOMAS, Collections.singleton("t1"))).tipo);
        // Hoy borra las tomas caducadas: solo queda su registro
        assertEquals(EstadoWidget.Tipo.TERMINADO, calcular("ana", null,
                datos("ana", "ana", HOY, AHORA, Collections.emptyList(), Collections.singleton("t1"))).tipo);
    }

    @Test
    public void juntaLosNombres() {
        assertEquals("Paracetamol + Medicamento", EstadoWidget.medicamentos(Arrays.asList(
                TOMAS.get(0), new Toma("t2", "m2", " ", 2, "14:00", "15:00")), "Medicamento"));
    }
}
