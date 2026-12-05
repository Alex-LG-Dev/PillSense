package com.equipo5.pillsense;

/** Un aviso del pastillero tal y como se guarda en avisos/{uidPaciente}/{id} */
public class Aviso {

    // Tipos que entiende la App. La pasarela guarda el tipo como texto.
    public static final String TOMA_OLVIDADA = "toma_olvidada";
    public static final String CAJON_EQUIVOCADO = "cajon_equivocado";
    public static final String CAJON_ABIERTO = "cajon_abierto";
    public static final String STOCK_BAJO = "stock_bajo";
    public static final String SIN_CONEXION = "sin_conexion";
    public static final String HUMEDAD = "humedad";

    public String tipo;
    public String texto;
    public long momento;   // milisegundos desde 1970 (fecha y hora a la vez)

    public Aviso() { }   // Firebase necesita el constructor vacío

    public String titulo() {
        if (tipo == null) return "Aviso";
        switch (tipo) {
            case TOMA_OLVIDADA: return "No se ha tomado";
            case CAJON_EQUIVOCADO: return "Cajón equivocado";
            case CAJON_ABIERTO: return "Cajón sin cerrar";
            case STOCK_BAJO: return "Quedan pocas";
            case SIN_CONEXION: return "Sin conexión";
            case HUMEDAD: return "Humedad alta";
            default: return "Aviso";
        }
    }
}
