package com.equipo5.pillsense;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Calcula la próxima toma de HOY (T130). No usa Android ni Firebase: la hora se le pasa,
 * así se puede probar con tests y usar desde cualquier pantalla.
 *
 * Reglas:
 *  - Una toma con registro de hoy (tomada u olvidada) ya está cerrada.
 *  - Una toma se cierra al llegar a su hora límite, igual que en la pestaña Hoy y en la pasarela.
 *  - Sin hora límite válida, solo cuenta hasta que pasa el minuto de su hora.
 *  - Las pastillas de la misma hora y el mismo cajón son la misma toma (como en la pasarela).
 *  - Nunca se propone una toma de mañana: las tomas no guardan ninguna repetición.
 */
public final class CalculadoraProximaToma {

    private static final int SIN_HORA = -1;

    /** La próxima toma: una hora, un cajón y todas sus pastillas. */
    public static final class Proxima {
        private final List<Toma> tomas;
        private final boolean yaEsLaHora;

        private Proxima(List<Toma> tomas, boolean yaEsLaHora) {
            this.tomas = Collections.unmodifiableList(tomas);
            this.yaEsLaHora = yaEsLaHora;
        }

        /** Las tomas de Firebase que la forman (al menos una). */
        public List<Toma> getTomas() { return tomas; }

        public String getHora() { return tomas.get(0).getHora(); }

        public int getCajon() { return tomas.get(0).getCajon(); }

        /** true si ya ha llegado su hora y sigue pendiente. */
        public boolean yaEsLaHora() { return yaEsLaHora; }
    }

    private CalculadoraProximaToma() { }

    /**
     * @param tomas    tomas del paciente
     * @param cerradas ids de las tomas que ya tienen registro hoy
     * @param ahora    hora actual, "HH:mm"
     * @return la próxima toma de hoy, o null si no queda ninguna
     */
    public static Proxima calcular(Collection<Toma> tomas, Set<String> cerradas, String ahora) {
        int minutoAhora = minutos(ahora);
        if (minutoAhora == SIN_HORA) return null;

        List<Toma> pendientes = pendientes(tomas, cerradas, minutoAhora);
        if (pendientes.isEmpty()) return null;

        Toma primera = pendientes.get(0);
        List<Toma> juntas = new ArrayList<>();
        for (Toma toma : pendientes) {
            if (minutos(toma.getHora()) == minutos(primera.getHora())
                    && toma.getCajon() == primera.getCajon()) {
                juntas.add(toma);
            }
        }
        return new Proxima(juntas, minutos(primera.getHora()) <= minutoAhora);
    }

    /**
     * Minuto del día (0-1439) en el que puede cambiar el resultado solo por pasar el tiempo:
     * la hora o el cierre de alguna toma pendiente. -1 si hoy ya no cambia.
     */
    public static int minutoProximoCambio(Collection<Toma> tomas, Set<String> cerradas, String ahora) {
        int minutoAhora = minutos(ahora);
        if (minutoAhora == SIN_HORA) return SIN_HORA;

        int proximo = SIN_HORA;
        for (Toma toma : pendientes(tomas, cerradas, minutoAhora)) {
            int hora = minutos(toma.getHora());
            int cambio = hora > minutoAhora ? hora : cierre(toma);
            if (cambio < 24 * 60 && (proximo == SIN_HORA || cambio < proximo)) proximo = cambio;
        }
        return proximo;
    }

    /** Las que quedan por tomar hoy, de la más temprana a la más tardía. */
    private static List<Toma> pendientes(Collection<Toma> tomas, Set<String> cerradas, int minutoAhora) {
        List<Toma> pendientes = new ArrayList<>();
        for (Toma toma : tomas) {
            if (toma == null || minutos(toma.getHora()) == SIN_HORA) continue;
            if (cerradas.contains(toma.getId())) continue;
            if (minutoAhora < cierre(toma)) pendientes.add(toma);
        }
        Collections.sort(pendientes, (a, b) -> {
            int porHora = Integer.compare(minutos(a.getHora()), minutos(b.getHora()));
            return porHora != 0 ? porHora : Integer.compare(a.getCajon(), b.getCajon());
        });
        return pendientes;
    }

    /** Primer minuto en el que la toma ya no está pendiente. */
    private static int cierre(Toma toma) {
        int limite = minutos(toma.getHoraLimite());
        return limite != SIN_HORA ? limite : minutos(toma.getHora()) + 1;
    }

    /** "HH:mm" en minutos desde medianoche, o -1 si no es una hora válida. */
    private static int minutos(String hora) {
        if (hora == null || !hora.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) return SIN_HORA;
        return Integer.parseInt(hora.substring(0, 2)) * 60 + Integer.parseInt(hora.substring(3));
    }
}
