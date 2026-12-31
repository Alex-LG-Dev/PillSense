package com.equipo5.pillsense;

/**
 * T129: reconoce en el acelerómetro los dos gestos que posponen el aviso: agitar el móvil
 * o ponerlo boca abajo. Sin nada de Android, para poder probarlo.
 */
final class DetectorGestoPosponer {

    private static final long MS = 1_000_000L;   // el sensor da la hora en nanosegundos

    // Lo que ya se estuviera moviendo al abrirse el aviso no cuenta
    static final long ESPERA_INICIAL = 1000 * MS;
    // Con más tiempo que este entre dos muestras no se sabe qué ha pasado en medio
    private static final long HUECO_MAXIMO = 500 * MS;

    // --- Agitar: varios tirones fuertes seguidos, cada uno en sentido contrario al anterior ---
    // Se exige con y sin la gravedad: al correr o al caerse, el "vuelo" (el sensor marca casi 0)
    // parecería un tirón hacia abajo
    private static final float FUERZA_TIRON = 12f;
    private static final int TIRONES = 5;
    private static final long ENTRE_TIRONES = 500 * MS;
    private static final float SUAVIZADO_GRAVEDAD = 200f * MS;

    // --- Dar la vuelta: de boca arriba a boca abajo, y quieto un momento ---
    private static final float Z_ARRIBA = 3f;      // también vale inclinado, como al leerlo en la mano
    private static final float Z_ABAJO = -8f;
    private static final long TIEMPO_ARRIBA = 300 * MS;
    private static final long TIEMPO_ABAJO = 500 * MS;
    private static final long VUELTA_MAXIMA = 2000 * MS;   // girarlo muy despacio no es el gesto
    private static final float QUIETO_MIN = 8f, QUIETO_MAX = 11.6f;

    private boolean empezado, reconocido;
    private long inicio, anterior;

    private float gx, gy, gz;              // gravedad estimada
    private float tx, ty, tz;              // último tirón
    private int tirones;
    private long ultimoTiron;

    private boolean arriba, abajo, vistoArriba;
    private long desdeArriba, desdeAbajo, ultimoArriba;

    /**
     * Una muestra del acelerómetro (m/s², con la gravedad incluida).
     *
     * @return true una sola vez: cuando se reconoce el gesto
     */
    boolean procesar(long nanos, float x, float y, float z) {
        if (reconocido) return false;
        if (!empezado) {
            empezado = true;
            inicio = nanos;
            reiniciar(nanos, x, y, z);
            return false;
        }
        long dt = nanos - anterior;
        if (dt <= 0) return false;
        if (dt > HUECO_MAXIMO) {
            reiniciar(nanos, x, y, z);
            return false;
        }
        anterior = nanos;

        float a = SUAVIZADO_GRAVEDAD / (SUAVIZADO_GRAVEDAD + dt);
        gx = a * gx + (1 - a) * x;
        gy = a * gy + (1 - a) * y;
        gz = a * gz + (1 - a) * z;
        if (nanos - inicio < ESPERA_INICIAL) return false;

        // Se miran siempre los dos, para que ninguno se salte muestras
        boolean agitado = modulo(x, y, z) >= FUERZA_TIRON
                && agitado(nanos, x - gx, y - gy, z - gz);
        boolean vuelta = dadoLaVuelta(nanos, x, y, z);
        reconocido = agitado || vuelta;
        return reconocido;
    }

    private void reiniciar(long nanos, float x, float y, float z) {
        anterior = nanos;
        gx = x;
        gy = y;
        gz = z;
        tirones = 0;
        arriba = abajo = vistoArriba = false;
    }

    private boolean agitado(long nanos, float x, float y, float z) {
        float fuerza = modulo(x, y, z);
        if (fuerza < FUERZA_TIRON) return false;

        if (tirones == 0 || nanos - ultimoTiron > ENTRE_TIRONES) {
            tirones = 1;
        } else {
            float coseno = (x * tx + y * ty + z * tz) / (fuerza * modulo(tx, ty, tz));
            if (coseno < -0.5f) tirones++;
            else if (coseno < 0.5f) return false;   // de lado: ni sigue el tirón ni lo invierte
        }
        tx = x;
        ty = y;
        tz = z;
        ultimoTiron = nanos;
        return tirones >= TIRONES;
    }

    private boolean dadoLaVuelta(long nanos, float x, float y, float z) {
        if (z >= Z_ARRIBA) {
            if (!arriba) desdeArriba = nanos;
            arriba = true;
            abajo = false;
            if (nanos - desdeArriba >= TIEMPO_ARRIBA) {
                vistoArriba = true;
                ultimoArriba = nanos;
            }
            return false;
        }
        arriba = false;

        float fuerza = modulo(x, y, z);
        if (z > Z_ABAJO || fuerza < QUIETO_MIN || fuerza > QUIETO_MAX) {
            abajo = false;
            return false;
        }
        if (!abajo) {
            abajo = true;
            desdeAbajo = nanos;
        }
        return vistoArriba && desdeAbajo - ultimoArriba <= VUELTA_MAXIMA
                && nanos - desdeAbajo >= TIEMPO_ABAJO;
    }

    private static float modulo(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
