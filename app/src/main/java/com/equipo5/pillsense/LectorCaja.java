package com.equipo5.pillsense;

import android.content.Context;
import android.graphics.Rect;
import android.net.Uri;
import android.util.Log;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * T132: lee la foto de la caja de un medicamento y saca su nombre.
 * El texto se lee en el propio móvil con ML Kit: la foto no se envía a ningún sitio.
 */
public final class LectorCaja {

    private static final String TAG = "LectorCaja";

    /** Recibe el nombre leído, o "" si no se ha encontrado ninguno. */
    public interface AlLeer {
        void nombreLeido(String nombre);
    }

    /** Una línea de texto de la caja y lo alta que es su letra en la foto. */
    static class Linea {
        final String texto;
        final int alto;

        Linea(String texto, int alto) {
            this.texto = texto;
            this.alto = alto;
        }
    }

    // Cantidades: "600 mg", "0,4 mg", "875", "20 mg/ml"...
    private static final String CANTIDAD =
            "(?i)\\d+([.,]\\d+)?\\s*(microgramos|miligramos|gramos|mcg|mg|µg|ml|ui|g|%)?(\\s*/\\s*ml)?(?![\\p{L}])";

    // Palabras de la caja que no son el nombre (sin tildes y en minúsculas)
    private static final Set<String> SOBRAN = new HashSet<>(Arrays.asList(
            "comprimido", "comprimidos", "capsula", "capsulas", "sobre", "sobres", "jarabe",
            "solucion", "suspension", "polvo", "granulado", "recubiertos", "recubierto", "pelicula",
            "duras", "dura", "blandas", "gastrorresistentes", "efervescentes", "bucodispersables",
            "liberacion", "prolongada", "con", "de", "para", "por", "via", "oral", "efg",
            "medicamento", "medicamentos", "sujeto", "prescripcion", "medica", "receta",
            "laboratorio", "laboratorios", "cinfa", "normon", "kern", "pharma", "stada", "teva",
            "sandoz", "ratiopharm", "viatris", "mylan", "aurovitas", "cinfamed", "bayer", "almirall"));

    private LectorCaja() { }

    /** Lee la foto y avisa con el nombre cuando termina. */
    public static void leerNombre(Context ctx, Uri foto, AlLeer alLeer) {
        InputImage imagen;
        try {
            imagen = InputImage.fromFilePath(ctx, foto); // ya tiene en cuenta si la foto está girada
        } catch (IOException e) {
            Log.w(TAG, "No se ha podido abrir la foto", e);
            alLeer.nombreLeido("");
            return;
        }

        List<String> comunes = new ArrayList<>();
        for (MedicamentoComun med : CatalogoMedicamentos.cargar(ctx)) comunes.add(med.getNombre());

        TextRecognizer lector = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        lector.process(imagen)
                .addOnSuccessListener(texto -> alLeer.nombreLeido(elegirNombre(lineasDe(texto), comunes)))
                .addOnFailureListener(e -> {
                    Log.w(TAG, "No se ha podido leer el texto", e);
                    alLeer.nombreLeido("");
                })
                .addOnCompleteListener(t -> lector.close());
    }

    private static List<Linea> lineasDe(Text texto) {
        List<Linea> lineas = new ArrayList<>();
        for (Text.TextBlock bloque : texto.getTextBlocks()) {
            for (Text.Line linea : bloque.getLines()) {
                Rect caja = linea.getBoundingBox();
                lineas.add(new Linea(linea.getText(), caja != null ? caja.height() : 0));
            }
        }
        return lineas;
    }

    /**
     * Primero busca un medicamento de la lista de comunes (T101).
     * Si no hay ninguno, se queda con el texto de letra más grande, que suele ser la marca.
     */
    static String elegirNombre(List<Linea> lineas, List<String> comunes) {
        for (int i = 0; i < lineas.size(); i++) {
            String comun = buscarComun(lineas.get(i).texto, comunes);
            if (comun.isEmpty()) continue;

            // Si lleva dos principios activos ("Amoxicilina/Ácido clavulánico") se ponen los dos,
            // aunque el segundo esté en la línea de abajo
            String linea = lineas.get(i).texto.trim();
            if (linea.matches(".*[/+]") && i + 1 < lineas.size()) {
                linea += lineas.get(i + 1).texto.trim();
            } else if (i + 1 < lineas.size() && lineas.get(i + 1).texto.trim().matches("[/+].*")) {
                linea += lineas.get(i + 1).texto.trim();
            }
            String limpia = limpiar(linea);
            return limpia.matches(".*[/+].*") ? limpia : comun;
        }

        String mejor = "";
        int altoMejor = -1;
        for (Linea linea : lineas) {
            String limpia = limpiar(linea.texto);
            boolean tieneNombre = limpia.replaceAll("[^\\p{L}]", "").length() >= 4;
            if (tieneNombre && linea.alto > altoMejor) {
                mejor = limpia;
                altoMejor = linea.alto;
            }
        }
        return mejor;
    }

    /** Devuelve el medicamento común que aparece en la línea, o "" si no hay ninguno. */
    private static String buscarComun(String linea, List<String> comunes) {
        String texto = " " + soloPalabras(linea) + " ";
        for (String comun : comunes) {
            if (texto.contains(" " + soloPalabras(comun) + " ")) return comun;
        }
        return "";
    }

    private static String soloPalabras(String texto) {
        return CatalogoMedicamentos.normalizar(texto).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Quita las cantidades y las palabras que sobran: "NOLOTIL 575 mg cápsulas" → "Nolotil". */
    private static String limpiar(String linea) {
        StringBuilder queda = new StringBuilder();
        for (String palabra : linea.replaceAll(CANTIDAD, " ").trim().split("\\s+")) {
            if (SOBRAN.contains(soloPalabras(palabra))) continue;
            queda.append(palabra).append(' ');
        }
        // Fuera los signos que se queden sueltos al principio o al final
        String limpia = queda.toString()
                .replaceAll("\\s*([/+])\\s*", "$1")
                .replaceAll("^[^\\p{L}]+|[^\\p{L})]+$", "");
        // Si está todo en mayúsculas, se deja solo la primera
        if (limpia.length() > 1 && limpia.equals(limpia.toUpperCase(Locale.ROOT))) {
            limpia = limpia.charAt(0) + limpia.substring(1).toLowerCase(Locale.ROOT);
        }
        return limpia;
    }
}