package com.equipo5.pillsense;

/** T128: decide si la batería está baja. Sin nada de Android, para poder probarlo. */
enum EstadoBateria {
    BAJA,
    /** Cargando, sin datos o entre los dos límites: ni se avisa ni se da por recuperada. */
    SIN_CAMBIOS,
    RECUPERADA;

    // Los límites habituales de Android para BATTERY_LOW y BATTERY_OKAY
    static final int BAJA_HASTA = 15;
    static final int RECUPERADA_DESDE = 20;

    /**
     * @param bajaSegunAndroid lo que dice el sistema, o null si no lo dice (antes de Android 9)
     */
    static EstadoBateria calcular(int porcentaje, boolean enchufado, Boolean bajaSegunAndroid) {
        if (porcentaje < 0) return SIN_CAMBIOS;
        boolean baja = bajaSegunAndroid != null ? bajaSegunAndroid : porcentaje <= BAJA_HASTA;
        if (baja) return enchufado ? SIN_CAMBIOS : BAJA;
        return porcentaje >= RECUPERADA_DESDE ? RECUPERADA : SIN_CAMBIOS;
    }
}
