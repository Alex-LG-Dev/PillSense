package com.equipo5.pillsense;

/**
 * Una presentación de la lista de medicamentos comunes (T101).
 * Solo sirve para rellenar el formulario: no se guarda en Firebase.
 */
public class MedicamentoComun {

    private final String nombre;   // principio activo, por ejemplo "Omeprazol"
    private final String dosis;    // cantidad por unidad del envase, por ejemplo "20 mg" (no es una pauta)
    private final String forma;    // "comprimidos", "cápsulas"... (solo se enseña en la lista)

    // Texto sin tildes y en minúsculas para buscar rápido
    private final String textoBusqueda;

    public MedicamentoComun(String nombre, String dosis, String forma) {
        this.nombre = nombre;
        this.dosis = dosis;
        this.forma = forma;
        this.textoBusqueda = CatalogoMedicamentos.normalizar(nombre + " " + dosis);
    }

    public String getNombre() { return nombre; }

    public String getDosis() { return dosis; }

    public String getForma() { return forma; }

    /**
     * Cada palabra buscada tiene que ser el principio de alguna palabra del medicamento.
     * Así "omep 20" encuentra "Omeprazol 20 mg" y "acido" encuentra "Ácido acetilsalicílico".
     */
    public boolean coincide(String[] palabrasBuscadas) {
        String[] palabras = textoBusqueda.split(" ");
        for (String buscada : palabrasBuscadas) {
            boolean encontrada = false;
            for (String palabra : palabras) {
                if (palabra.startsWith(buscada)) {
                    encontrada = true;
                    break;
                }
            }
            if (!encontrada) return false;
        }
        return true;
    }

    /** Lo que lee TalkBack y lo que se ve si no hay diseño propio. */
    @Override
    public String toString() {
        return nombre + " " + dosis + ", " + forma;
    }
}
