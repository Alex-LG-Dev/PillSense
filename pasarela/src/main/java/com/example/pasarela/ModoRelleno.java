package com.example.pasarela;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * T105: modo relleno del pastillero. Sin Firebase ni MQTT, para poder probarlo con tests
 * (ModoRellenoTest) y con un reloj controlado: la hora siempre se pasa como parámetro, en
 * milisegundos y en hora del SERVIDOR de Firebase (la misma con la que la App guarda el inicio).
 *
 * El cuidador lo activa desde la App en pastilleros/{idPastillero}/modoRelleno. Fases:
 *  - DESCONOCIDA: la pasarela acaba de arrancar y aún no ha leído Firebase. No se sabe si se
 *    está rellenando, así que las aperturas y los avisos esperan (no se registra nada a ciegas).
 *  - NORMAL: las aperturas son tomas (T082) y los avisos se guardan.
 *  - ACTIVO: abrir un cajón no es una toma y no se guardan los avisos de cajón equivocado,
 *    pastilla no cogida, cajón abierto ni stock bajo. Las tapas se siguen siguiendo (EstadoTapas).
 *  - PESANDO: el modo ha terminado (a mano o a los 10 min) y el pastillero está pesando los
 *    cajones. Las aperturas ya vuelven a ser tomas, pero los avisos de peso siguen parados
 *    hasta que se guarda el nuevo stock (o se deja de esperar), porque el peso de antes ya no vale.
 *
 * La sesión es la hora de activación (inicio): identifica cada relleno.
 */
final class ModoRelleno {

    /** Se desactiva solo a los 10 minutos de activarlo. */
    static final long DURACION_MS = 10 * 60 * 1000L;
    /** Tiempo máximo esperando el peso de los cajones al salir del modo. */
    static final long ESPERA_PESOS_MS = 2 * 60 * 1000L;

    // Tipos de aviso (como Aviso.java de la App, más el de pastilla no cogida)
    static final String CAJON_EQUIVOCADO = "cajon_equivocado";
    static final String CAJON_ABIERTO = "cajon_abierto";
    static final String STOCK_BAJO = "stock_bajo";
    static final String PASTILLA_NO_COGIDA = "pastilla_no_cogida";

    /** Avisos que no se guardan mientras se rellena. */
    static final Set<String> AVISOS_PARADOS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            CAJON_EQUIVOCADO, CAJON_ABIERTO, STOCK_BAJO, PASTILLA_NO_COGIDA)));
    /** Avisos que dependen del peso: siguen parados hasta tener el stock nuevo. */
    static final Set<String> AVISOS_DE_PESO = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            STOCK_BAJO, PASTILLA_NO_COGIDA)));

    enum Fase { DESCONOCIDA, NORMAL, ACTIVO, PESANDO }

    /** Lo que tiene que hacer la pasarela después de un cambio. */
    enum Accion {
        NADA,
        /** Publicar el estado (retenido) en MQTT: p. ej. al arrancar, para borrar un "activo" viejo. */
        PUBLICAR,
        /** Empieza un relleno: publicar el estado para que el pastillero encienda el LED y la pantalla. */
        ACTIVAR,
        /** Termina un relleno: publicar que tiene que pesar los cajones. */
        FINALIZAR,
        /** No han llegado pesos válidos a tiempo: se cierra sin tocar el stock. */
        SIN_PESOS
    }

    /** Resultado de un cambio. escribirFin = la pasarela tiene que guardar el fin en Firebase (por tiempo). */
    static final class Cambio {
        final Accion accion;
        final long sesion;
        final boolean escribirFin;

        Cambio(Accion accion, long sesion, boolean escribirFin) {
            this.accion = accion;
            this.sesion = sesion;
            this.escribirFin = escribirFin;
        }

        static final Cambio NADA = new Cambio(Accion.NADA, 0, false);
    }

    /** Lo necesario del nodo modoRelleno de Firebase (null si no existe). */
    static final class Nodo {
        final Boolean activo;
        final Long inicio;
        final String uid;
        final Long sesionPesada;   // pesaje/sesion: de qué relleno se guardó ya el peso

        Nodo(Boolean activo, Long inicio, String uid, Long sesionPesada) {
            this.activo = activo;
            this.inicio = inicio;
            this.uid = uid;
            this.sesionPesada = sesionPesada;
        }
    }

    private Fase fase = Fase.DESCONOCIDA;
    private long sesion = 0;            // relleno actual o último (0 = ninguno)
    private long inicioPesaje = 0;      // cuándo se pidió pesar
    private boolean guardandoPesos = false;
    // Último relleno terminado aquí: si Firebase aún dice "activo" para él (todavía no se ha
    // guardado el fin por tiempo), no se vuelve a activar
    private long sesionTerminada = 0;

    synchronized Fase fase() {
        return fase;
    }

    synchronized long sesion() {
        return sesion;
    }

    synchronized boolean conocida() {
        return fase != Fase.DESCONOCIDA;
    }

    /** true si una apertura nueva de un cajón cuenta como toma. Solo con la fase ya conocida. */
    synchronized boolean registraTomas() {
        return fase == Fase.NORMAL || fase == Fase.PESANDO;
    }

    /** true si un aviso del pastillero de este tipo NO se tiene que guardar ahora. */
    synchronized boolean paraAviso(String tipo) {
        if (fase == Fase.ACTIVO) return AVISOS_PARADOS.contains(tipo);
        if (fase == Fase.PESANDO) return AVISOS_DE_PESO.contains(tipo);
        return false;
    }

    /**
     * Ha cambiado (o se ha leído por primera vez) pastilleros/{id}/modoRelleno.
     * Solo vale si es del paciente vinculado ahora: uno de otro paciente es como si no hubiera.
     */
    synchronized Cambio desdeFirebase(Nodo nodo, String uidVinculado, long ahora) {
        boolean delPaciente = nodo != null && nodo.inicio != null
                && uidVinculado != null && uidVinculado.equals(nodo.uid);

        if (delPaciente && Boolean.TRUE.equals(nodo.activo)) {
            long inicio = nodo.inicio;
            if (inicio == sesionTerminada) return Cambio.NADA;           // ya terminado aquí por tiempo
            if (fase == Fase.ACTIVO && sesion == inicio) return revisar(ahora);
            if (ahora >= inicio + DURACION_MS) {
                // Se activó mientras la pasarela estaba parada y ya han pasado los 10 minutos
                return terminar(inicio, ahora, true);
            }
            fase = Fase.ACTIVO;
            sesion = inicio;
            guardandoPesos = false;
            return new Cambio(Accion.ACTIVAR, inicio, false);
        }

        // Desactivado, borrado o de otro paciente
        if (fase == Fase.ACTIVO) {
            return terminar(sesion, ahora, false);                      // lo ha terminado el cuidador
        }
        if (fase == Fase.DESCONOCIDA) {
            // Al arrancar: si un relleno terminó con la pasarela parada, aún no se ha pesado
            if (delPaciente && Boolean.FALSE.equals(nodo.activo)
                    && !nodo.inicio.equals(nodo.sesionPesada)) {
                return terminar(nodo.inicio, ahora, false);
            }
            fase = Fase.NORMAL;
            if (delPaciente) sesion = nodo.inicio;
            return new Cambio(Accion.PUBLICAR, sesion, false);
        }
        return Cambio.NADA;
    }

    /** Se llama cada segundo: fin automático a los 10 minutos y espera máxima de los pesos. */
    synchronized Cambio revisar(long ahora) {
        if (fase == Fase.ACTIVO && ahora >= sesion + DURACION_MS) {
            return terminar(sesion, ahora, true);
        }
        if (fase == Fase.PESANDO && !guardandoPesos && ahora >= inicioPesaje + ESPERA_PESOS_MS) {
            fase = Fase.NORMAL;
            return new Cambio(Accion.SIN_PESOS, sesion, false);
        }
        return Cambio.NADA;
    }

    /**
     * Han llegado pesos (ya comprobados) de esta sesión. true = hay que guardarlos; después hay
     * que llamar a pesajeGuardado. false = no se esperaban (viejos, repetidos o de otro relleno).
     */
    synchronized boolean tomarPesos(long sesionPesos) {
        if (fase != Fase.PESANDO || sesionPesos != sesion || guardandoPesos) return false;
        guardandoPesos = true;
        return true;
    }

    /** El stock nuevo ya está guardado (o no se ha podido): vuelven los avisos de peso. */
    synchronized void pesajeGuardado(long sesionPesos) {
        if (fase == Fase.PESANDO && sesionPesos == sesion) {
            fase = Fase.NORMAL;
            guardandoPesos = false;
        }
    }

    /**
     * Texto retenido de pillsense/{uid}/relleno para el pastillero (null si aún no se sabe).
     *  - {"activo":true,"sesion":S,"fin":F}   -> LED del cajón y "Modo relleno" en pantalla hasta F
     *  - {"activo":false,"sesion":S,"pesar":true} -> salir del modo y pesar los 4 cajones
     *  - {"activo":false,"sesion":S} o {"activo":false} -> funcionamiento normal
     */
    synchronized String mensajeMqtt() {
        switch (fase) {
            case ACTIVO:
                return "{\"activo\":true,\"sesion\":" + sesion + ",\"fin\":" + (sesion + DURACION_MS) + "}";
            case PESANDO:
                return "{\"activo\":false,\"sesion\":" + sesion + ",\"pesar\":true}";
            case NORMAL:
                return sesion > 0 ? "{\"activo\":false,\"sesion\":" + sesion + "}" : "{\"activo\":false}";
            default:
                return null;
        }
    }

    // Siempre con el candado cogido. Manual y por tiempo terminan igual: a pesar.
    private Cambio terminar(long sesionFin, long ahora, boolean porTiempo) {
        fase = Fase.PESANDO;
        sesion = sesionFin;
        sesionTerminada = sesionFin;
        inicioPesaje = ahora;
        guardandoPesos = false;
        return new Cambio(Accion.FINALIZAR, sesionFin, porTiempo);
    }
}
