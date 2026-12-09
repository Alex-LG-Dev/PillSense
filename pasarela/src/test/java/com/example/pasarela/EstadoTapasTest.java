package com.example.pasarela;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** T082: una apertura (cerrado -> abierto) marca la toma una sola vez. */
public class EstadoTapasTest {

    @Test
    public void laPrimeraAperturaCuenta() {
        // Al arrancar la pasarela no sabemos cómo está la tapa
        assertTrue(new EstadoTapas().abrir("p/1"));
    }

    @Test
    public void abiertoRepetidoSinCerrarNoCuenta() {
        EstadoTapas tapas = new EstadoTapas();
        assertTrue(tapas.abrir("p/1"));
        assertFalse(tapas.abrir("p/1"));   // rebote o mensaje duplicado
        assertFalse(tapas.abrir("p/1"));
    }

    @Test
    public void despuesDeCerrarLaSiguienteAperturaCuenta() {
        EstadoTapas tapas = new EstadoTapas();
        assertTrue(tapas.abrir("p/1"));
        tapas.cerrar("p/1");
        assertTrue(tapas.abrir("p/1"));     // sin esperar ningún tiempo
    }

    @Test
    public void cerradoSinAbrirNoCambiaNada() {
        EstadoTapas tapas = new EstadoTapas();
        tapas.cerrar("p/1");
        assertTrue(tapas.abrir("p/1"));
    }

    @Test
    public void cadaCajonYPacienteVaAparte() {
        EstadoTapas tapas = new EstadoTapas();
        assertTrue(tapas.abrir("p/1"));
        assertTrue(tapas.abrir("p/2"));
        assertTrue(tapas.abrir("q/1"));
    }

    @Test
    public void siSePierdeLaConexionLaSiguienteAperturaCuenta() {
        // Con la tapa "abierta" se corta MQTT y se pierde el "cerrado"
        EstadoTapas tapas = new EstadoTapas();
        assertTrue(tapas.abrir("p/1"));
        tapas.olvidarTodas();
        assertTrue(tapas.abrir("p/1"));
    }
}
