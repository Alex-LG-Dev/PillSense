package com.example.pasarela;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * T105: pesos de los cajones que manda el pastillero al salir del modo relleno.
 * Sin Firebase ni MQTT, para probarlo con tests (PesajeRellenoTest).
 *
 * Llega en pillsense/{uid}/pesos, sin retener:
 *   {"sesion":1765290000000,"pesos":[12.5,8.0,null,20.1]}
 * - sesion: el inicio del relleno que se le pidió pesar (para no usar pesos viejos).
 * - pesos: gramos de los cajones 1 a 4, en orden. null = ese cajón no se ha podido pesar.
 *
 * Solo se guardan como stock los pesos válidos. Uno que falte, no sea un número, sea negativo
 * o pase del máximo del sensor se descarta y ese cajón se queda con el stock que tenía.
 */
final class PesajeRelleno {

    static final int CAJONES = 4;
    /**
     * Más de esto no puede ser una lectura real de un cajón (error del sensor).
     * PENDIENTE de confirmar con el equipo de hardware según la célula de carga que se use.
     */
    static final double PESO_MAXIMO_G = 5000;

    private static final Pattern SESION = Pattern.compile("\"sesion\"\\s*:\\s*(\\d{1,15})\\s*[,}]");
    private static final Pattern PESOS = Pattern.compile("\"pesos\"\\s*:\\s*\\[([^\\[\\]]*)\\]");

    /** Mensaje ya leído. sesion = null si el mensaje no se entiende. */
    static final class Lectura {
        final Long sesion;
        final Map<Integer, Double> validos;   // cajón (1-4) -> gramos

        Lectura(Long sesion, Map<Integer, Double> validos) {
            this.sesion = sesion;
            this.validos = validos;
        }

        boolean hayAlguno() {
            return sesion != null && !validos.isEmpty();
        }
    }

    private static final Lectura NO_VALIDA = new Lectura(null, Collections.emptyMap());

    private PesajeRelleno() { }

    static Lectura leer(String texto) {
        if (texto == null) return NO_VALIDA;
        Matcher sesion = SESION.matcher(texto);
        Matcher pesos = PESOS.matcher(texto);
        if (!sesion.find() || !pesos.find()) return NO_VALIDA;

        String lista = pesos.group(1).trim();
        String[] valores = lista.isEmpty() ? new String[0] : lista.split(",");
        // Más de 4 valores: el mensaje está mal, mejor no fiarse de ninguno
        if (valores.length > CAJONES) return NO_VALIDA;

        Map<Integer, Double> validos = new TreeMap<>();
        for (int i = 0; i < valores.length; i++) {
            Double gramos = pesoValido(valores[i].trim());
            if (gramos != null) validos.put(i + 1, gramos);
        }
        return new Lectura(Long.parseLong(sesion.group(1)), validos);
    }

    /** El peso en gramos si es una lectura real, o null. */
    static Double pesoValido(String valor) {
        if (valor == null || valor.isEmpty() || "null".equals(valor)) return null;
        double gramos;
        try {
            gramos = Double.parseDouble(valor);
        } catch (NumberFormatException e) {
            return null;
        }
        if (Double.isNaN(gramos) || Double.isInfinite(gramos)) return null;
        if (gramos < 0 || gramos > PESO_MAXIMO_G) return null;
        return gramos;
    }
}
