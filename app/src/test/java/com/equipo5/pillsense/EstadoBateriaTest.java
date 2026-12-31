package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EstadoBateriaTest {

    @Test
    public void mandaLoQueDiceAndroid() {
        assertEquals(EstadoBateria.BAJA, EstadoBateria.calcular(18, false, true));
        assertEquals(EstadoBateria.RECUPERADA, EstadoBateria.calcular(20, false, false));
    }

    @Test
    public void sinDatoDeAndroidSeUsaElPorcentaje() {
        assertEquals(EstadoBateria.BAJA, EstadoBateria.calcular(15, false, null));
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(16, false, null));
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(19, false, null));
        assertEquals(EstadoBateria.RECUPERADA, EstadoBateria.calcular(20, false, null));
    }

    @Test
    public void enchufadoNoAvisaPeroTampocoSeDaPorRecuperada() {
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(10, true, true));
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(10, true, null));
        assertEquals(EstadoBateria.RECUPERADA, EstadoBateria.calcular(50, true, false));
    }

    @Test
    public void reiniciarElMovilConPocaBateriaNoCuentaComoRecuperada() {
        // Recién encendido, Android todavía no la marca como baja
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(10, false, false));
    }

    @Test
    public void sinPorcentajeNoSeDecideNada() {
        assertEquals(EstadoBateria.SIN_CAMBIOS, EstadoBateria.calcular(-1, false, true));
    }
}
