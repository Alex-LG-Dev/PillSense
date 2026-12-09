package com.equipo5.pillsense;

import java.util.Locale;

/**
 * T105: qué se muestra del modo relleno según pastilleros/{id}/modoRelleno.
 * Sin nada de Android para poder probarlo con un test normal (EstadoRellenoTest).
 *
 * modoRelleno = {activo, inicio, uid, por, fin?, motivoFin?, finPor?, pesaje?: {sesion, momento, cajones}}
 *  - inicio: hora del servidor al activarlo (ServerValue.TIMESTAMP). Es también la "sesión".
 *  - La pasarela lo termina a los 10 minutos y, al recibir los pesos, apunta el pesaje.
 * Todas las horas son del servidor (hora del móvil + desfase), como en EstadoConexion.
 */
public final class EstadoRelleno {

    public enum Tipo {
        /** Nunca se ha usado, es de otro paciente o no hay datos. */
        INACTIVO,
        ACTIVO,
        /** Ha terminado y el pastillero está pesando los cajones. */
        PESANDO,
        /** Ha terminado y se ha guardado el peso de al menos un cajón como stock nuevo. */
        STOCK_ACTUALIZADO,
        /** Ha terminado pero no ha llegado ningún peso válido: el stock no ha cambiado. */
        SIN_PESOS
    }

    /** Igual que ModoRelleno.DURACION_MS de la pasarela. */
    public static final long DURACION_MS = 10 * 60 * 1000L;
    /** La pasarela espera los pesos 2 minutos; la App un poco más antes de decir que no han llegado. */
    public static final long ESPERA_PESAJE_MS = 3 * 60 * 1000L;
    public static final int CAJONES = 4;

    private EstadoRelleno() { }

    /**
     * @param activo         modoRelleno/activo
     * @param inicio         modoRelleno/inicio (hora del servidor)
     * @param uidNodo        modoRelleno/uid (paciente para el que se activó)
     * @param uidPaciente    paciente que se está viendo
     * @param fin            modoRelleno/fin (null si no ha terminado)
     * @param sesionPesada   modoRelleno/pesaje/sesion
     * @param cajonesPesados modoRelleno/pesaje/cajones
     * @param ahora          hora actual del servidor
     */
    public static Tipo calcular(Boolean activo, Long inicio, String uidNodo, String uidPaciente,
                                Long fin, Long sesionPesada, Long cajonesPesados, long ahora) {
        if (activo == null || inicio == null || uidPaciente == null || !uidPaciente.equals(uidNodo)) {
            return Tipo.INACTIVO;
        }
        if (activo) {
            if (ahora < inicio + DURACION_MS) return Tipo.ACTIVO;
            // Ya han pasado los 10 minutos: la pasarela lo está terminando
            fin = inicio + DURACION_MS;
        }
        if (inicio.equals(sesionPesada)) {
            return cajonesPesados != null && cajonesPesados > 0 ? Tipo.STOCK_ACTUALIZADO : Tipo.SIN_PESOS;
        }
        long terminado = fin != null ? fin : inicio + DURACION_MS;
        return ahora - terminado < ESPERA_PESAJE_MS ? Tipo.PESANDO : Tipo.SIN_PESOS;
    }

    /** Milisegundos que quedan hasta que se desactive solo (nunca negativo). */
    public static long restante(long inicio, long ahora) {
        return Math.max(0, inicio + DURACION_MS - ahora);
    }

    /** 9 min 5 s -> "09:05". Redondea hacia arriba para no enseñar 00:00 antes de tiempo. */
    public static String textoRestante(long milis) {
        long segundos = (milis + 999) / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", segundos / 60, segundos % 60);
    }

    /** Texto bajo el botón "Modo relleno" (null = no se muestra nada). fecha = "dd/MM HH:mm" del fin. */
    public static String textoUltimoRelleno(Tipo tipo, String fecha, Long cajonesPesados) {
        switch (tipo) {
            case PESANDO:
                return "Modo relleno terminado. El pastillero está pesando los cajones para actualizar el stock…";
            case STOCK_ACTUALIZADO:
                long n = cajonesPesados != null ? cajonesPesados : 0;
                return "Último relleno: " + fecha + ". Stock actualizado en " + n + " de " + CAJONES + " cajones.";
            case SIN_PESOS:
                return "Último relleno: " + fecha + ". No ha llegado el peso de los cajones: el stock no ha cambiado.";
            default:
                return null;
        }
    }
}
