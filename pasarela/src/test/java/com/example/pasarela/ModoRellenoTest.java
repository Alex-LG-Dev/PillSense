package com.example.pasarela;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * T105: modo relleno. La hora es un número que pasa el test (no hay que esperar 10 minutos).
 * Las aperturas se deciden como en Pasarela.procesar: primero EstadoTapas (apertura nueva) y
 * luego ModoRelleno.registraTomas().
 */
public class ModoRellenoTest {

    private static final String PACIENTE = "pacienteT097";
    private static final String OTRO = "otroPaciente";
    private static final long INICIO = 1_765_290_000_000L;   // hora del servidor al activar
    private static final long MIN = 60_000L;

    private static ModoRelleno.Nodo activo(long inicio) {
        return new ModoRelleno.Nodo(true, inicio, PACIENTE, null);
    }

    private static ModoRelleno.Nodo terminado(long inicio, Long sesionPesada) {
        return new ModoRelleno.Nodo(false, inicio, PACIENTE, sesionPesada);
    }

    /** Pasarela recién arrancada que ya ha leído Firebase sin relleno. */
    private static ModoRelleno normal() {
        ModoRelleno modo = new ModoRelleno();
        modo.desdeFirebase(null, PACIENTE, INICIO - MIN);
        return modo;
    }

    /** Lo mismo que hace Pasarela.procesar con un "abierto": true si se marca la toma. */
    private static boolean abrir(EstadoTapas tapas, ModoRelleno modo, int cajon) {
        return tapas.abrir(PACIENTE + "/" + cajon) && modo.registraTomas();
    }

    // ---------- Antes de leer Firebase ----------

    @Test
    public void alArrancarNoSeSabeYNoSeRegistraNada() {
        ModoRelleno modo = new ModoRelleno();
        assertFalse(modo.conocida());
        assertFalse(modo.registraTomas());
        assertNull(modo.mensajeMqtt());   // no se publica nada a ciegas
    }

    @Test
    public void alLeerFirebaseSinRellenoEsNormalYSePublica() {
        ModoRelleno modo = new ModoRelleno();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(null, PACIENTE, INICIO);
        assertEquals(ModoRelleno.Accion.PUBLICAR, cambio.accion);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
        assertTrue(modo.registraTomas());
        assertEquals("{\"activo\":false}", modo.mensajeMqtt());   // borra un "activo" retenido viejo
    }

    // ---------- 1-5: activar, sin tomas ni avisos ----------

    @Test
    public void activarDesdeLaApp() {
        ModoRelleno modo = normal();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO + 500);
        assertEquals(ModoRelleno.Accion.ACTIVAR, cambio.accion);
        assertEquals(INICIO, cambio.sesion);
        assertEquals(ModoRelleno.Fase.ACTIVO, modo.fase());
        assertEquals("{\"activo\":true,\"sesion\":" + INICIO + ",\"fin\":" + (INICIO + 10 * MIN) + "}",
                modo.mensajeMqtt());
    }

    @Test
    public void elMismoSnapshotRepetidoNoActivaDosVeces() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertEquals(ModoRelleno.Accion.NADA, modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO + MIN).accion);
    }

    @Test
    public void conElModoActivoAbrirLosCuatroCajonesNoRegistraTomas() {
        ModoRelleno modo = normal();
        EstadoTapas tapas = new EstadoTapas();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        for (int cajon = 1; cajon <= 4; cajon++) {
            assertFalse("cajón " + cajon, abrir(tapas, modo, cajon));
            tapas.cerrar(PACIENTE + "/" + cajon);
            assertFalse("cajón " + cajon + " otra vez", abrir(tapas, modo, cajon));
        }
    }

    @Test
    public void conElModoActivoSeParanLosAvisosDeCajonYDePeso() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertTrue(modo.paraAviso("cajon_equivocado"));
        assertTrue(modo.paraAviso("cajon_abierto"));
        assertTrue(modo.paraAviso("stock_bajo"));
        assertTrue(modo.paraAviso("pastilla_no_cogida"));
        // Los demás (p. ej. humedad) siguen
        assertFalse(modo.paraAviso("humedad"));
    }

    @Test
    public void sinModoLosAvisosSeGuardan() {
        ModoRelleno modo = normal();
        for (String tipo : ModoRelleno.AVISOS_PARADOS) assertFalse(tipo, modo.paraAviso(tipo));
    }

    // ---------- 6: desactivar a mano ----------

    @Test
    public void desactivarDesdeLaAppPidePesar() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        ModoRelleno.Cambio cambio = modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + 3 * MIN);
        assertEquals(ModoRelleno.Accion.FINALIZAR, cambio.accion);
        assertFalse(cambio.escribirFin);   // ya lo ha guardado la App
        assertEquals(ModoRelleno.Fase.PESANDO, modo.fase());
        assertEquals("{\"activo\":false,\"sesion\":" + INICIO + ",\"pesar\":true}", modo.mensajeMqtt());
    }

    @Test
    public void borrarElNodoTambienTermina() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertEquals(ModoRelleno.Accion.FINALIZAR, modo.desdeFirebase(null, PACIENTE, INICIO + MIN).accion);
    }

    // ---------- 7: a los 10 minutos ----------

    @Test
    public void seDesactivaSoloALosDiezMinutosExactos() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertEquals(ModoRelleno.Accion.NADA, modo.revisar(INICIO + 10 * MIN - 1).accion);
        assertEquals(ModoRelleno.Fase.ACTIVO, modo.fase());

        ModoRelleno.Cambio cambio = modo.revisar(INICIO + 10 * MIN);
        assertEquals(ModoRelleno.Accion.FINALIZAR, cambio.accion);
        assertTrue(cambio.escribirFin);   // la pasarela guarda el fin en Firebase
        assertEquals(ModoRelleno.Fase.PESANDO, modo.fase());
        // Revisar otra vez no lo termina dos veces
        assertEquals(ModoRelleno.Accion.NADA, modo.revisar(INICIO + 10 * MIN + 1000).accion);
    }

    @Test
    public void manualYPorTiempoTerminanIgual() {
        ModoRelleno manual = normal();
        manual.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        manual.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + MIN);

        ModoRelleno tiempo = normal();
        tiempo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        tiempo.revisar(INICIO + 10 * MIN);

        assertEquals(manual.fase(), tiempo.fase());
        assertEquals(manual.mensajeMqtt(), tiempo.mensajeMqtt());
    }

    @Test
    public void siFirebaseSigueDiciendoActivoDespuesDelFinNoSeReactiva() {
        // La pasarela lo ha terminado por tiempo pero el fin aún no se ha guardado en Firebase
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        modo.revisar(INICIO + 10 * MIN);
        assertEquals(ModoRelleno.Accion.NADA, modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO + 10 * MIN + 5).accion);
        assertEquals(ModoRelleno.Fase.PESANDO, modo.fase());
        // Y cuando llega el fin guardado tampoco cambia nada
        assertEquals(ModoRelleno.Accion.NADA,
                modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + 10 * MIN + 9).accion);
    }

    // ---------- 8 y 14: pesos y stock ----------

    @Test
    public void pesosDelRellenoSeGuardanUnaVez() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        modo.revisar(INICIO + 10 * MIN);

        assertTrue(modo.paraAviso("stock_bajo"));          // hasta tener el stock nuevo
        assertTrue(modo.paraAviso("pastilla_no_cogida"));
        assertFalse(modo.paraAviso("cajon_equivocado"));   // el modo ya ha terminado

        assertTrue(modo.tomarPesos(INICIO));
        assertFalse(modo.tomarPesos(INICIO));              // mensaje repetido mientras se guarda
        modo.pesajeGuardado(INICIO);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
        assertFalse(modo.tomarPesos(INICIO));              // repetido después de guardar
        assertFalse(modo.paraAviso("stock_bajo"));         // vuelven los avisos de peso
        assertEquals("{\"activo\":false,\"sesion\":" + INICIO + "}", modo.mensajeMqtt());
    }

    @Test
    public void pesosDeOtroRellenoONoPedidosSeIgnoran() {
        ModoRelleno modo = normal();
        assertFalse(modo.tomarPesos(INICIO));              // nadie los ha pedido
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertFalse(modo.tomarPesos(INICIO));              // todavía rellenando
        modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + MIN);
        assertFalse(modo.tomarPesos(INICIO - 10 * MIN));   // de un relleno anterior
        assertTrue(modo.tomarPesos(INICIO));
    }

    @Test
    public void sinPesosValidosSeDejaDeEsperarSinTocarElStock() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        long fin = INICIO + 2 * MIN;
        modo.desdeFirebase(terminado(INICIO, null), PACIENTE, fin);
        assertEquals(ModoRelleno.Accion.NADA, modo.revisar(fin + ModoRelleno.ESPERA_PESOS_MS - 1).accion);
        ModoRelleno.Cambio cambio = modo.revisar(fin + ModoRelleno.ESPERA_PESOS_MS);
        assertEquals(ModoRelleno.Accion.SIN_PESOS, cambio.accion);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
        assertFalse(modo.tomarPesos(INICIO));              // los que lleguen tarde ya no valen
        assertFalse(modo.paraAviso("stock_bajo"));
    }

    @Test
    public void mientrasSeGuardaElStockNoSeCierraPorTiempo() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO);
        assertTrue(modo.tomarPesos(INICIO));
        assertEquals(ModoRelleno.Accion.NADA, modo.revisar(INICIO + ModoRelleno.ESPERA_PESOS_MS + 1).accion);
        assertTrue(modo.paraAviso("stock_bajo"));
    }

    // ---------- 9: después del modo vuelven las tomas ----------

    @Test
    public void despuesDelModoVuelvenLasTomas() {
        ModoRelleno modo = normal();
        EstadoTapas tapas = new EstadoTapas();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertFalse(abrir(tapas, modo, 2));
        tapas.cerrar(PACIENTE + "/2");
        modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + MIN);

        assertTrue(modo.registraTomas());                  // también mientras pesa
        assertTrue(abrir(tapas, modo, 2));                 // apertura nueva = toma (T082)
    }

    @Test
    public void unaTapaAbiertaParaRellenarNoCuentaAlSalirDelModo() {
        ModoRelleno modo = normal();
        EstadoTapas tapas = new EstadoTapas();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        assertFalse(abrir(tapas, modo, 3));                // se abre para rellenar...
        modo.revisar(INICIO + 10 * MIN);                   // ...y se acaba el tiempo con la tapa abierta
        assertFalse(abrir(tapas, modo, 3));                // un "abierto" repetido no es una toma
        tapas.cerrar(PACIENTE + "/3");
        assertTrue(abrir(tapas, modo, 3));                 // la siguiente apertura real sí
    }

    // ---------- 10 y 11: reinicios ----------

    @Test
    public void alReiniciarLaPasarelaSeMantieneElTiempoQueQuedaba() {
        // La pasarela arranca a los 4 minutos de activarlo: no vuelve a contar 10 minutos
        ModoRelleno modo = new ModoRelleno();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO + 4 * MIN);
        assertEquals(ModoRelleno.Accion.ACTIVAR, cambio.accion);
        assertEquals(ModoRelleno.Accion.NADA, modo.revisar(INICIO + 10 * MIN - 1).accion);
        assertEquals(ModoRelleno.Accion.FINALIZAR, modo.revisar(INICIO + 10 * MIN).accion);
    }

    @Test
    public void alReiniciarDespuesDeLosDiezMinutosTerminaEnseguida() {
        ModoRelleno modo = new ModoRelleno();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO + 25 * MIN);
        assertEquals(ModoRelleno.Accion.FINALIZAR, cambio.accion);
        assertTrue(cambio.escribirFin);
        assertFalse(modo.paraAviso("cajon_equivocado"));
        assertTrue(modo.registraTomas());
    }

    @Test
    public void alReiniciarSiTerminoSinPesarSePidePesar() {
        // El cuidador lo terminó con la pasarela parada: el pastillero sigue en modo relleno
        ModoRelleno modo = new ModoRelleno();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + 30 * MIN);
        assertEquals(ModoRelleno.Accion.FINALIZAR, cambio.accion);
        assertFalse(cambio.escribirFin);
        assertTrue(modo.tomarPesos(INICIO));
    }

    @Test
    public void alReiniciarSiYaSePesoEsNormal() {
        ModoRelleno modo = new ModoRelleno();
        ModoRelleno.Cambio cambio = modo.desdeFirebase(terminado(INICIO, INICIO), PACIENTE, INICIO + 30 * MIN);
        assertEquals(ModoRelleno.Accion.PUBLICAR, cambio.accion);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
        assertFalse(modo.tomarPesos(INICIO));
    }

    // ---------- 15 y aislamiento entre pacientes ----------

    @Test
    public void unRellenoDeOtroPacienteNoAfecta() {
        ModoRelleno modo = normal();
        ModoRelleno.Nodo deOtro = new ModoRelleno.Nodo(true, INICIO, OTRO, null);
        assertEquals(ModoRelleno.Accion.NADA, modo.desdeFirebase(deOtro, PACIENTE, INICIO).accion);
        assertTrue(modo.registraTomas());
        assertFalse(modo.paraAviso("cajon_equivocado"));
    }

    @Test
    public void sinPacienteVinculadoNoSeActiva() {
        ModoRelleno modo = new ModoRelleno();
        modo.desdeFirebase(activo(INICIO), null, INICIO);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
    }

    @Test
    public void nodoIncompletoNoActiva() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(new ModoRelleno.Nodo(true, null, PACIENTE, null), PACIENTE, INICIO);
        assertEquals(ModoRelleno.Fase.NORMAL, modo.fase());
    }

    @Test
    public void unRellenoNuevoMientrasSePesaAnulaElPesajeViejo() {
        ModoRelleno modo = normal();
        modo.desdeFirebase(activo(INICIO), PACIENTE, INICIO);
        modo.desdeFirebase(terminado(INICIO, null), PACIENTE, INICIO + MIN);
        long nuevo = INICIO + 2 * MIN;
        assertEquals(ModoRelleno.Accion.ACTIVAR, modo.desdeFirebase(activo(nuevo), PACIENTE, nuevo).accion);
        assertFalse(modo.tomarPesos(INICIO));
        assertFalse(modo.registraTomas());
    }
}
