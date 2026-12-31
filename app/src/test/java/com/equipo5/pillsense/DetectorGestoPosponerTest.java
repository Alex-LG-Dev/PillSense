package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Test;

/** T129: qué movimientos posponen el aviso y cuáles no. */
public class DetectorGestoPosponerTest {

    private static final float G = 9.81f;
    private static final int PASO_MS = 20;   // unas 50 muestras por segundo

    private DetectorGestoPosponer detector;
    private long ms;
    private int veces;

    @Before
    public void preparar() {
        detector = new DetectorGestoPosponer();
        ms = 5_000;
        veces = 0;
    }

    private void muestra(double x, double y, double z) {
        if (detector.procesar(ms * 1_000_000L, (float) x, (float) y, (float) z)) veces++;
        ms += PASO_MS;
    }

    private void quieto(int duracion, double x, double y, double z) {
        for (int t = 0; t < duracion; t += PASO_MS) muestra(x, y, z);
    }

    private void bocaArriba(int duracion) {
        quieto(duracion, 0, 0, G);
    }

    private void bocaAbajo(int duracion) {
        quieto(duracion, 0, 0, -G);
    }

    /** Gira sobre un lado, de "desde" a "hasta" grados (0 = boca arriba, 180 = boca abajo). */
    private void girar(int duracion, double desde, double hasta) {
        for (int t = 0; t < duracion; t += PASO_MS) {
            double grados = Math.toRadians(desde + (hasta - desde) * t / duracion);
            muestra(G * Math.sin(grados), 0, G * Math.cos(grados));
        }
    }

    /** Vaivén de lado a lado con el móvil boca arriba. */
    private void vaiven(int duracion, double fuerza, double porSegundo) {
        for (int t = 0; t < duracion; t += PASO_MS) {
            muestra(fuerza * Math.sin(2 * Math.PI * porSegundo * t / 1000), 0, G);
        }
    }

    // ---------- Gestos que sí posponen ----------

    @Test
    public void agitarloPospone() {
        bocaArriba(1500);
        vaiven(1500, 25, 4);
        assertEquals(1, veces);
    }

    @Test
    public void ponerloBocaAbajoPospone() {
        bocaArriba(1500);
        girar(600, 0, 180);
        bocaAbajo(700);
        assertEquals(1, veces);
    }

    @Test
    public void darleLaVueltaDesdeLaManoPospone() {
        quieto(1500, 0, G * Math.sin(Math.toRadians(60)), G * Math.cos(Math.toRadians(60)));
        girar(600, 60, 180);
        bocaAbajo(700);
        assertEquals(1, veces);
    }

    @Test
    public void elMismoGestoSoloCuentaUnaVez() {
        bocaArriba(1500);
        vaiven(5000, 25, 4);
        girar(600, 0, 180);
        bocaAbajo(2000);
        bocaArriba(1000);
        bocaAbajo(2000);
        assertEquals(1, veces);
    }

    // ---------- Movimientos sin querer ----------

    @Test
    public void quietoNoPospone() {
        bocaArriba(10_000);
        assertEquals(0, veces);
    }

    @Test
    public void unGolpeNoPospone() {
        bocaArriba(1500);
        quieto(60, 30, 0, G);
        quieto(60, -30, 0, G);
        bocaArriba(2000);
        assertEquals(0, veces);
    }

    @Test
    public void golpesSeparadosNoSeSuman() {
        bocaArriba(1500);
        for (int i = 0; i < 8; i++) {
            quieto(60, i % 2 == 0 ? 30 : -30, 0, G);
            bocaArriba(800);
        }
        assertEquals(0, veces);
    }

    @Test
    public void moverloSuaveNoPospone() {
        bocaArriba(1500);
        vaiven(5000, 7, 3);
        assertEquals(0, veces);
    }

    @Test
    public void correrConElMovilEnElBolsilloNoPospone() {
        quieto(1500, 0, G, 0);
        for (int zancada = 0; zancada < 20; zancada++) {   // pisada fuerte y luego "vuelo"
            quieto(120, 0, 3 * G, 0);
            quieto(240, 0, 0, 0);
        }
        assertEquals(0, veces);
    }

    @Test
    public void cogerloDeLaMesaBocaAbajoNoPospone() {
        bocaAbajo(3000);
        girar(600, 180, 40);
        quieto(3000, 0, G * Math.sin(Math.toRadians(40)), G * Math.cos(Math.toRadians(40)));
        assertEquals(0, veces);
    }

    @Test
    public void bocaAbajoSoloUnInstanteNoPospone() {
        bocaArriba(1500);
        girar(400, 0, 180);
        bocaAbajo(200);
        girar(400, 180, 0);
        bocaArriba(2000);
        assertEquals(0, veces);
    }

    @Test
    public void ponerloDeLadoOGirarloMuyDespacioNoPospone() {
        bocaArriba(1500);
        girar(600, 0, 90);
        quieto(3000, G, 0, 0);
        girar(600, 90, 180);
        bocaAbajo(3000);
        assertEquals(0, veces);
    }

    @Test
    public void loQueYaSeMoviaAlAbrirseElAvisoNoCuenta() {
        vaiven(900, 25, 4);
        bocaArriba(3000);
        assertEquals(0, veces);
    }

    @Test
    public void unParonDelSensorEmpiezaDeCero() {
        bocaArriba(1500);
        ms += 1000;
        bocaAbajo(3000);
        assertEquals(0, veces);
    }
}
