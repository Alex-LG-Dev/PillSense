package com.example.pasarela;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;
import java.util.TreeMap;

/** T105: solo los pesos reales de los cajones se guardan como stock. */
public class PesajeRellenoTest {

    private static Map<Integer, Double> pesos(Object... cajonYPeso) {
        Map<Integer, Double> mapa = new TreeMap<>();
        for (int i = 0; i < cajonYPeso.length; i += 2) {
            mapa.put((Integer) cajonYPeso[i], ((Number) cajonYPeso[i + 1]).doubleValue());
        }
        return mapa;
    }

    @Test
    public void cuatroPesosValidos() {
        PesajeRelleno.Lectura l = PesajeRelleno.leer(
                "{\"sesion\":1765290000000,\"pesos\":[12.5,8,0.0,20.1]}");
        assertEquals(Long.valueOf(1765290000000L), l.sesion);
        assertEquals(pesos(1, 12.5, 2, 8, 3, 0.0, 4, 20.1), l.validos);
        assertTrue(l.hayAlguno());
    }

    @Test
    public void conEspaciosYOrdenCambiado() {
        PesajeRelleno.Lectura l = PesajeRelleno.leer(
                "{ \"pesos\" : [ 1.5 , 2.5 , 3.5 , 4.5 ] , \"sesion\" : 42 }");
        assertEquals(Long.valueOf(42), l.sesion);
        assertEquals(4, l.validos.size());
    }

    @Test
    public void losInvalidosSeDescartanYLosDemasSeQuedan() {
        PesajeRelleno.Lectura l = PesajeRelleno.leer(
                "{\"sesion\":7,\"pesos\":[null,-3.2,\"abc\",15.0]}");
        assertEquals(pesos(4, 15.0), l.validos);
    }

    @Test
    public void nanInfinitoYDemasiadoGrandeNoValen() {
        assertNull(PesajeRelleno.pesoValido("NaN"));
        assertNull(PesajeRelleno.pesoValido("Infinity"));
        assertNull(PesajeRelleno.pesoValido("-0.1"));
        assertNull(PesajeRelleno.pesoValido(String.valueOf(PesajeRelleno.PESO_MAXIMO_G + 1)));
        assertEquals(Double.valueOf(PesajeRelleno.PESO_MAXIMO_G),
                PesajeRelleno.pesoValido(String.valueOf(PesajeRelleno.PESO_MAXIMO_G)));
        assertEquals(Double.valueOf(0), PesajeRelleno.pesoValido("0"));
    }

    @Test
    public void faltanCajones() {
        // Solo han llegado dos: los cajones 3 y 4 se quedan con su stock
        PesajeRelleno.Lectura l = PesajeRelleno.leer("{\"sesion\":7,\"pesos\":[10,11]}");
        assertEquals(pesos(1, 10, 2, 11), l.validos);
    }

    @Test
    public void ningunoValidoNoCambiaNada() {
        PesajeRelleno.Lectura l = PesajeRelleno.leer("{\"sesion\":7,\"pesos\":[null,null,null,null]}");
        assertEquals(Long.valueOf(7), l.sesion);
        assertFalse(l.hayAlguno());
        assertFalse(PesajeRelleno.leer("{\"sesion\":7,\"pesos\":[]}").hayAlguno());
    }

    @Test
    public void masDeCuatroValoresEsUnMensajeMalo() {
        PesajeRelleno.Lectura l = PesajeRelleno.leer("{\"sesion\":7,\"pesos\":[1,2,3,4,5]}");
        assertNull(l.sesion);
        assertFalse(l.hayAlguno());
    }

    @Test
    public void sinSesionOConFormatoMaloNoVale() {
        assertNull(PesajeRelleno.leer("{\"pesos\":[1,2,3,4]}").sesion);
        assertNull(PesajeRelleno.leer("{\"sesion\":\"x\",\"pesos\":[1,2,3,4]}").sesion);
        assertNull(PesajeRelleno.leer("12.5").sesion);
        assertNull(PesajeRelleno.leer("").sesion);
        assertNull(PesajeRelleno.leer(null).sesion);
        assertFalse(PesajeRelleno.leer("{\"sesion\":7}").hayAlguno());
    }
}
