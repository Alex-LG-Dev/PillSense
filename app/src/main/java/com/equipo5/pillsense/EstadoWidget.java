package com.equipo5.pillsense;

import java.util.List;
import java.util.Set;

/**
 * T130: decide qué enseña el widget con los datos guardados en el móvil.
 * No usa Android ni Firebase, así se puede probar con tests.
 */
final class EstadoWidget {

    enum Tipo {
        SIN_SESION,
        SIN_PACIENTE,   // cuidador que no ha elegido a ningún paciente
        CARGANDO,       // todavía no se ha leído nada
        SIN_ACCESO,     // Firebase no deja leer las tomas (por ejemplo, ya no es su cuidador)
        SIN_DATOS,      // no hay datos de hoy: no se enseña nada que pueda ser de otro día
        SIN_TOMAS,
        TERMINADO,      // hoy ya no queda ninguna
        TOMA
    }

    /** Cómo acabó el último intento de leer Firebase. */
    enum Lectura { NINGUNA, BIEN, SIN_PACIENTE, SIN_ACCESO, SIN_CONEXION, ERROR }

    /** Si pasa este tiempo sin leer Firebase, se avisa de que los datos son viejos. */
    static final long MAX_SIN_ACTUALIZAR_MS = 60 * 60_000L;

    /** Lo que se guardó en la última lectura buena de Firebase. */
    static final class Datos {
        final String uidSesion;
        final String uidPaciente;
        final String nombrePaciente;   // null si el que usa el móvil es el propio paciente
        final String fecha;            // "yyyy-MM-dd" de los registros leídos
        final long actualizado;
        final List<Toma> tomas;
        final Set<String> cerradas;

        Datos(String uidSesion, String uidPaciente, String nombrePaciente, String fecha,
              long actualizado, List<Toma> tomas, Set<String> cerradas) {
            this.uidSesion = uidSesion;
            this.uidPaciente = uidPaciente;
            this.nombrePaciente = nombrePaciente;
            this.fecha = fecha;
            this.actualizado = actualizado;
            this.tomas = tomas;
            this.cerradas = cerradas;
        }

        boolean esDelPropioPaciente() { return uidSesion.equals(uidPaciente); }
    }

    final Tipo tipo;
    final CalculadoraProximaToma.Proxima proxima;   // solo con TOMA
    final boolean sinConexion;
    final boolean desactualizado;

    private EstadoWidget(Tipo tipo, CalculadoraProximaToma.Proxima proxima,
                         boolean sinConexion, boolean desactualizado) {
        this.tipo = tipo;
        this.proxima = proxima;
        this.sinConexion = sinConexion;
        this.desactualizado = desactualizado;
    }

    /**
     * @param uidSesion       quien ha iniciado sesión, o null
     * @param pacienteElegido paciente que ha elegido el cuidador, o null
     * @param datos           última lectura buena, o null
     * @param lectura         cómo acabó el último intento de leer Firebase
     */
    static EstadoWidget calcular(String uidSesion, String pacienteElegido, Datos datos,
                                 Lectura lectura, String hoy, String hora, long ahora) {
        if (uidSesion == null) return simple(Tipo.SIN_SESION, false);
        boolean sinConexion = lectura == Lectura.SIN_CONEXION;
        if (!sonDeEstaSesion(datos, uidSesion, pacienteElegido)) {
            if (lectura == Lectura.SIN_PACIENTE && pacienteElegido == null) {
                return simple(Tipo.SIN_PACIENTE, false);
            }
            if (lectura == Lectura.SIN_ACCESO) return simple(Tipo.SIN_ACCESO, false);
            boolean fallo = sinConexion || lectura == Lectura.ERROR;
            return simple(fallo ? Tipo.SIN_DATOS : Tipo.CARGANDO, sinConexion);
        }

        boolean viejo = lectura == Lectura.ERROR
                || ahora < datos.actualizado
                || ahora - datos.actualizado >= MAX_SIN_ACTUALIZAR_MS;
        // Los registros son de un día concreto: con los de ayer no se sabe qué falta hoy
        if (!hoy.equals(datos.fecha)) return new EstadoWidget(Tipo.SIN_DATOS, null, sinConexion, true);

        CalculadoraProximaToma.Proxima proxima =
                CalculadoraProximaToma.calcular(datos.tomas, datos.cerradas, hora);
        Tipo tipo = proxima != null ? Tipo.TOMA
                : datos.tomas.isEmpty() && datos.cerradas.isEmpty() ? Tipo.SIN_TOMAS
                : Tipo.TERMINADO;
        return new EstadoWidget(tipo, proxima, sinConexion, viejo);
    }

    /** Nunca se enseñan datos de otra cuenta ni de un paciente que ya no es el elegido. */
    static boolean sonDeEstaSesion(Datos datos, String uidSesion, String pacienteElegido) {
        if (datos == null || uidSesion == null || !uidSesion.equals(datos.uidSesion)) return false;
        return datos.esDelPropioPaciente() || datos.uidPaciente.equals(pacienteElegido);
    }

    /** De quién hay que leer las tomas, o null si es un cuidador que no ha elegido paciente. */
    static String pacienteALeer(String uidSesion, String rol, String pacienteElegido) {
        return "paciente".equals(rol) ? uidSesion : pacienteElegido;
    }

    private static EstadoWidget simple(Tipo tipo, boolean sinConexion) {
        return new EstadoWidget(tipo, null, sinConexion, false);
    }

    /** Nombres de las pastillas de la toma, separados por " + ". */
    static String medicamentos(List<Toma> tomas, String sinNombre) {
        StringBuilder texto = new StringBuilder();
        for (Toma toma : tomas) {
            String nombre = toma.getNombreMedicamento();
            if (texto.length() > 0) texto.append(" + ");
            texto.append(nombre == null || nombre.trim().isEmpty() ? sinNombre : nombre.trim());
        }
        return texto.toString();
    }
}
