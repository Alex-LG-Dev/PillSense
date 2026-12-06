package com.equipo5.pillsense;

/**
 * T097: qué estado de conexión se muestra según pastilleros/{id}/estado, que escribe la pasarela.
 * Sin nada de Android para poder probarlo con un test normal.
 */
public final class EstadoConexion {

    public enum Tipo { SIN_DATOS, CONECTADO, DESCONECTADO, EN_REPOSO }

    // La pasarela pone "revisado" cada 30 s. Si lleva más de esto sin hacerlo, la Raspberry o
    // Mosquitto no responden y el último estado ya no es fiable.
    public static final long MAX_SIN_REVISAR_MS = 2 * 60 * 1000;

    private EstadoConexion() { }

    /**
     * @param estado      "conectado", "desconectado" o "durmiendo" (o null si no hay nada)
     * @param uidEstado   paciente para el que la pasarela escribió el estado
     * @param uidPaciente paciente que se está viendo
     * @param revisado    última vez (hora del servidor) que la pasarela confirmó el estado
     * @param ahora       hora actual del servidor
     */
    public static Tipo calcular(String estado, String uidEstado, String uidPaciente,
                                Long revisado, long ahora) {
        // Nunca "Conectado" por defecto: sin datos, de otro paciente o viejos -> Sin datos
        if (estado == null || uidPaciente == null || !uidPaciente.equals(uidEstado)) return Tipo.SIN_DATOS;
        if (revisado == null || ahora - revisado > MAX_SIN_REVISAR_MS) return Tipo.SIN_DATOS;
        switch (estado) {
            case "conectado": return Tipo.CONECTADO;
            case "desconectado": return Tipo.DESCONECTADO;
            case "durmiendo": return Tipo.EN_REPOSO;
            default: return Tipo.SIN_DATOS;
        }
    }

    public static String texto(Tipo tipo) {
        switch (tipo) {
            case CONECTADO: return "●  Conectado";
            case DESCONECTADO: return "●  Desconectado";
            case EN_REPOSO: return "●  En reposo";
            default: return "●  Sin datos";
        }
    }
}
