package com.equipo5.pillsense;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Reparto del PDF del historial en páginas y de la gráfica en bloques (T103). */
public class GeneradorPdfHistorialTest {

    @Test
    public void sinFilas_unaPagina() {
        List<Integer> inicios = GeneradorPdfHistorial.repartirEnPaginas(new int[0], 100, 200);
        assertEquals(Arrays.asList(0), inicios);
    }

    @Test
    public void todoCabeEnLaPrimera() {
        int[] altos = {20, 20, 20, 20, 20};   // 100 justos
        assertEquals(Arrays.asList(0),
                GeneradorPdfHistorial.repartirEnPaginas(altos, 100, 200));
    }

    @Test
    public void unaFilaDeMas_pasaALaSegunda() {
        int[] altos = {20, 20, 20, 20, 20, 20};
        assertEquals(Arrays.asList(0, 5),
                GeneradorPdfHistorial.repartirEnPaginas(altos, 100, 200));
    }

    @Test
    public void lasSiguientesPaginasUsanSuPropioEspacio() {
        int[] altos = new int[12];
        Arrays.fill(altos, 25);
        // Primera: 2 filas (50). Resto: 4 filas (100) por página
        assertEquals(Arrays.asList(0, 2, 6, 10),
                GeneradorPdfHistorial.repartirEnPaginas(altos, 50, 100));
    }

    @Test
    public void filasAltasPorNombresLargos() {
        int[] altos = {20, 60, 20, 60, 20};
        assertEquals(Arrays.asList(0, 2, 4),
                GeneradorPdfHistorial.repartirEnPaginas(altos, 90, 90));
    }

    @Test
    public void filaMasAltaQueLaPagina_vaSolaYNoSeQuedaEnBucle() {
        int[] altos = {20, 500, 20};
        assertEquals(Arrays.asList(0, 1, 2),
                GeneradorPdfHistorial.repartirEnPaginas(altos, 100, 100));
    }

    // ------------------------------------------------------------- bloques de la gráfica

    @Test
    public void unaSemana_unSoloBloque() {
        List<int[]> bloques = GeneradorPdfHistorial.trocearEnBloques(7, 14);
        assertEquals(1, bloques.size());
        assertArrayEquals(new int[]{0, 7}, bloques.get(0));
    }

    @Test
    public void catorceDiasJustos_unSoloBloque() {
        List<int[]> bloques = GeneradorPdfHistorial.trocearEnBloques(14, 14);
        assertEquals(1, bloques.size());
        assertArrayEquals(new int[]{0, 14}, bloques.get(0));
    }

    @Test
    public void rangoLargo_bloquesDeCatorceSinPerderDias() {
        List<int[]> bloques = GeneradorPdfHistorial.trocearEnBloques(31, 14);
        assertEquals(3, bloques.size());
        assertArrayEquals(new int[]{0, 14}, bloques.get(0));
        assertArrayEquals(new int[]{14, 28}, bloques.get(1));
        assertArrayEquals(new int[]{28, 31}, bloques.get(2));
    }

    @Test
    public void todosLosDiasEstanEnAlgunBloque() {
        for (int dias = 1; dias <= 400; dias++) {
            int contados = 0, siguiente = 0;
            for (int[] b : GeneradorPdfHistorial.trocearEnBloques(dias, 14)) {
                assertEquals(siguiente, b[0]);        // seguidos, sin huecos ni repetidos
                assertTrue(b[1] - b[0] <= 14);
                contados += b[1] - b[0];
                siguiente = b[1];
            }
            assertEquals(dias, contados);
        }
    }

    @Test
    public void sinDias_sinBloques() {
        assertTrue(GeneradorPdfHistorial.trocearEnBloques(0, 14).isEmpty());
    }

    // ------------------------------------------------------------- gráfica + tabla

    @Test
    public void laCabeceraDeLaTablaCuentaEnLaPrimeraFilaDeCadaPagina() {
        // Un bloque de gráfica (60) y filas de 20; cabecera de tabla de 10
        int[] altos = {60, 20, 20, 20, 20};
        boolean[] esFila = {false, true, true, true, true};
        // Primera página 100: bloque (60) + cabecera (10) + fila (20) = 90; la siguiente no cabe.
        // Resto 50: cabecera (10) + 2 filas (40) = 50.
        assertEquals(Arrays.asList(0, 2, 4),
                GeneradorPdfHistorial.repartirEnPaginas(altos, esFila, 10, 100, 50));
    }

    @Test
    public void unBloqueDeGraficaNoSeParte_pasaEnteroALaPaginaSiguiente() {
        int[] altos = {60, 60, 20};
        boolean[] esFila = {false, false, true};
        assertEquals(Arrays.asList(0, 1),
                GeneradorPdfHistorial.repartirEnPaginas(altos, esFila, 10, 100, 100));
    }

    @Test
    public void siNoCabeCabeceraYFila_laTablaEmpiezaEnLaPaginaSiguiente() {
        int[] altos = {80, 20};
        boolean[] esFila = {false, true};
        // Quedan 20: la fila cabría, pero no con su cabecera (10)
        assertEquals(Arrays.asList(0, 1),
                GeneradorPdfHistorial.repartirEnPaginas(altos, esFila, 10, 100, 100));
    }
}
