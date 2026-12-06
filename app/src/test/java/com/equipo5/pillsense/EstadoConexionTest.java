package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EstadoConexionTest {

    private static final long AHORA = 1_000_000_000L;
    private static final String PACIENTE = "uidPaciente";

    private static EstadoConexion.Tipo calcular(String estado, String uid, Long revisado) {
        return EstadoConexion.calcular(estado, uid, PACIENTE, revisado, AHORA);
    }

    @Test
    public void sinDatosNoSeMuestraConectado() {
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular(null, null, null));
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular("conectado", PACIENTE, null));
    }

    @Test
    public void estadoDeOtroPacienteNoSirve() {
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular("conectado", "otroPaciente", AHORA));
        assertEquals(EstadoConexion.Tipo.SIN_DATOS,
                EstadoConexion.calcular("conectado", PACIENTE, null, AHORA, AHORA));
    }

    @Test
    public void estadoViejoPasaASinDatos() {
        long viejo = AHORA - EstadoConexion.MAX_SIN_REVISAR_MS - 1;
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular("conectado", PACIENTE, viejo));
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular("desconectado", PACIENTE, viejo));
    }

    @Test
    public void estadosRecientes() {
        long reciente = AHORA - 30_000;
        assertEquals(EstadoConexion.Tipo.CONECTADO, calcular("conectado", PACIENTE, reciente));
        assertEquals(EstadoConexion.Tipo.DESCONECTADO, calcular("desconectado", PACIENTE, reciente));
        assertEquals(EstadoConexion.Tipo.EN_REPOSO, calcular("durmiendo", PACIENTE, reciente));
        assertEquals(EstadoConexion.Tipo.SIN_DATOS, calcular("raro", PACIENTE, reciente));
    }

    @Test
    public void textos() {
        assertEquals("●  Conectado", EstadoConexion.texto(EstadoConexion.Tipo.CONECTADO));
        assertEquals("●  Desconectado", EstadoConexion.texto(EstadoConexion.Tipo.DESCONECTADO));
        assertEquals("●  Sin datos", EstadoConexion.texto(EstadoConexion.Tipo.SIN_DATOS));
    }
}
