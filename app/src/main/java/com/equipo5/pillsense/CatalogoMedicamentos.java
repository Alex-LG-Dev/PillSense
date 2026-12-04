package com.equipo5.pillsense;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Lista de medicamentos comunes (T101) para añadirlos sin escribirlos.
 * Se lee de assets/medicamentos_comunes.json, que viene dentro de la app (no usa Firebase ni internet).
 * Los datos se han comprobado en CIMA (AEMPS). La dosis es la del envase, no una pauta de tratamiento.
 */
public final class CatalogoMedicamentos {

    private static final String TAG = "CatalogoMedicamentos";
    private static final String ARCHIVO = "medicamentos_comunes.json";

    // Se lee una sola vez y se reutiliza
    private static List<MedicamentoComun> cache;

    private CatalogoMedicamentos() { }

    /** Devuelve la lista. Si el archivo falla, devuelve una lista vacía y se puede seguir escribiendo a mano. */
    public static synchronized List<MedicamentoComun> cargar(Context ctx) {
        if (cache != null) return cache;

        List<MedicamentoComun> lista = new ArrayList<>();
        try {
            JSONArray medicamentos = new JSONObject(leerArchivo(ctx)).getJSONArray("medicamentos");
            for (int i = 0; i < medicamentos.length(); i++) {
                JSONObject med = medicamentos.getJSONObject(i);
                String nombre = med.optString("nombre").trim();
                String dosis = med.optString("dosis").trim();
                String forma = med.optString("forma").trim();
                // Una entrada sin nombre o sin dosis no sirve para rellenar el formulario
                if (!nombre.isEmpty() && !dosis.isEmpty()) {
                    lista.add(new MedicamentoComun(nombre, dosis, forma));
                }
            }
        } catch (IOException | JSONException e) {
            Log.w(TAG, "No se ha podido leer la lista de medicamentos comunes", e);
            lista.clear();
        }
        cache = Collections.unmodifiableList(lista);
        return cache;
    }

    /** Quita tildes, pasa a minúsculas y deja un solo espacio entre palabras: "Ácido  ACETIL" → "acido acetil". */
    public static String normalizar(String texto) {
        if (texto == null) return "";
        String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return sinTildes.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
    }

    private static String leerArchivo(Context ctx) throws IOException {
        try (InputStream entrada = ctx.getAssets().open(ARCHIVO)) {
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int leidos;
            while ((leidos = entrada.read(buffer)) != -1) {
                salida.write(buffer, 0, leidos);
            }
            return new String(salida.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
