package com.example.pasarela;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * T082: decide qué tomas se marcan como tomadas cuando se abre la tapa de un cajón.
 * No usa Firebase, así se puede probar con tests (SeleccionTomaTest).
 *
 * Una apertura = una toma. Todas las pastillas del mismo cajón a la MISMA hora son la misma
 * toma (aunque en Firebase cada una tenga su idToma), así que se marcan juntas. Pastillas a
 * horas distintas son tomas distintas, aunque sus franjas se solapen.
 *
 * Para cada pastilla se usan las mismas reglas que la App:
 *  - Solo si ya es la hora (en Inicio y en el aviso tampoco se puede marcar antes).
 *  - Solo antes de la hora límite (a partir de ahí la App la da por olvidada y la quita de Hoy).
 *  - Nunca una que ya tenga registro "tomada" u "olvidada".
 * Si hay varias horas posibles, la más cercana a ahora (como hacía antes marcarTomada).
 */
final class SeleccionToma {

    static final String TOMADA = "tomada";
    static final String OLVIDADA = "olvidada";

    /** Lo necesario de una toma. estadoRegistro = estado de hoy en registros (null si no hay). */
    static final class Candidata {
        final String id;
        final Integer cajon;
        final String hora;
        final String horaLimite;
        final String estadoRegistro;

        Candidata(String id, Integer cajon, String hora, String horaLimite, String estadoRegistro) {
            this.id = id;
            this.cajon = cajon;
            this.hora = hora;
            this.horaLimite = horaLimite;
            this.estadoRegistro = estadoRegistro;
        }
    }

    private SeleccionToma() { }

    /**
     * Ids de las pastillas que se acaban de tomar (todas del cajón y de la misma hora), ordenados.
     * Lista vacía si ninguna de ese cajón está en su franja.
     */
    static List<String> elegir(List<Candidata> tomas, int cajon, LocalTime ahora) {
        LocalTime minuto = ahora.truncatedTo(ChronoUnit.MINUTES);   // la App compara "HH:mm"

        // 1) La hora de la toma: de las que se pueden marcar, la más cercana a ahora
        LocalTime horaElegida = null;
        for (Candidata toma : tomas) {
            if (!sePuedeMarcar(toma, cajon, minuto)) continue;
            LocalTime hora = LocalTime.parse(toma.hora);
            if (horaElegida == null || hora.isAfter(horaElegida)) horaElegida = hora;   // ya es <= ahora
        }
        List<String> ids = new ArrayList<>();
        if (horaElegida == null) return ids;

        // 2) Todas las pastillas de esa misma hora que todavía se pueden marcar
        for (Candidata toma : tomas) {
            if (sePuedeMarcar(toma, cajon, minuto) && LocalTime.parse(toma.hora).equals(horaElegida)) {
                ids.add(toma.id);
            }
        }
        Collections.sort(ids);   // siempre en el mismo orden
        return ids;
    }

    /** true si al abrir este cajón ahora (en "HH:mm") esta pastilla cuenta como tomada. */
    static boolean sePuedeMarcar(Candidata toma, int cajon, LocalTime ahora) {
        if (toma == null || toma.id == null || toma.cajon == null || toma.cajon != cajon) return false;
        if (registroCerrado(toma.estadoRegistro)) return false;

        LocalTime hora = leerHora(toma.hora);
        LocalTime limite = leerHora(toma.horaLimite);
        // Sin hora límite válida no sabemos hasta cuándo vale: mejor no marcar nada
        if (hora == null || limite == null || !limite.isAfter(hora)) return false;

        return !ahora.isBefore(hora) && ahora.isBefore(limite);
    }

    /** Un registro "tomada" u "olvidada" ya no se cambia desde el pastillero (ni su horaReal). */
    static boolean registroCerrado(String estado) {
        return TOMADA.equals(estado) || OLVIDADA.equals(estado);
    }

    private static LocalTime leerHora(String texto) {
        if (texto == null) return null;
        try {
            return LocalTime.parse(texto);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
