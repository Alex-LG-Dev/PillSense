package com.example.pasarela;

import java.util.HashSet;
import java.util.Set;

/**
 * T082: estado de la tapa de cada cajón, para que una apertura marque la toma una sola vez.
 * El pastillero manda "abierto" al abrir y "cerrado" al cerrar (con su propio antirrebote).
 * Una apertura nueva es el paso de cerrada a abierta:
 *  - "abierto" con la tapa ya abierta = mensaje repetido, no cuenta.
 *  - Estado desconocido (la pasarela acaba de arrancar o se ha perdido la conexión y puede
 *    faltar algún "cerrado") = la siguiente apertura sí cuenta.
 * No hace falta ningún tiempo de espera. La clave es "uid/cajon".
 */
final class EstadoTapas {

    // Cajones con la tapa abierta. Si no está aquí, está cerrada o no lo sabemos.
    private final Set<String> abiertas = new HashSet<>();

    /** Llega "abierto". true si es una apertura nueva (antes cerrada o desconocida). */
    synchronized boolean abrir(String clave) {
        return abiertas.add(clave);
    }

    /** Llega "cerrado": la siguiente apertura de este cajón contará. */
    synchronized void cerrar(String clave) {
        abiertas.remove(clave);
    }

    /** Se ha podido perder algún mensaje: ya no sabemos cómo están las tapas. */
    synchronized void olvidarTodas() {
        abiertas.clear();
    }
}
