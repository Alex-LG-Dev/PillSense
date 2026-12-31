package com.equipo5.pillsense;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * T130: copia en el móvil de la última lectura del widget, para repintarlo sin conexión.
 * No entra en las copias de seguridad (backup_rules y data_extraction_rules).
 *
 * Cada vez que se borra (cerrar sesión, cambiar de paciente) cambia la "época". Una lectura que
 * empezó antes del borrado lleva la época vieja y ya no se puede guardar.
 */
final class DatosWidget {

    private static final String PREFS = "PillSenseWidget";
    private static final String CLAVE_DATOS = "datos";
    private static final String CLAVE_LECTURA = "lectura";
    private static final String CLAVE_EPOCA = "epoca";

    private DatosWidget() { }

    static synchronized int epoca(Context ctx) {
        return prefs(ctx).getInt(CLAVE_EPOCA, 0);
    }

    /** Borra todo lo del paciente. commit(): tiene que estar borrado aunque se cierre la App. */
    static synchronized void borrar(Context ctx) {
        int siguiente = epoca(ctx) + 1;
        prefs(ctx).edit().clear().putInt(CLAVE_EPOCA, siguiente).commit();
    }

    /** Guarda una lectura buena, salvo que mientras tanto se hayan borrado los datos. */
    static synchronized void guardar(Context ctx, int epoca, EstadoWidget.Datos datos) {
        if (epoca != epoca(ctx)) return;
        try {
            prefs(ctx).edit()
                    .putString(CLAVE_DATOS, aJson(datos))
                    .putString(CLAVE_LECTURA, EstadoWidget.Lectura.BIEN.name())
                    .commit();
        } catch (JSONException e) {
            guardarFallo(ctx, epoca, EstadoWidget.Lectura.ERROR);
        }
    }

    /** Apunta que no se ha podido leer. Sin paciente o sin acceso, los datos viejos se borran. */
    static synchronized void guardarFallo(Context ctx, int epoca, EstadoWidget.Lectura lectura) {
        if (epoca != epoca(ctx)) return;
        SharedPreferences.Editor editor = prefs(ctx).edit().putString(CLAVE_LECTURA, lectura.name());
        if (lectura == EstadoWidget.Lectura.SIN_PACIENTE || lectura == EstadoWidget.Lectura.SIN_ACCESO) {
            editor.remove(CLAVE_DATOS);
        }
        editor.commit();
    }

    /** Última lectura buena, o null. */
    static synchronized EstadoWidget.Datos leer(Context ctx) {
        String json = prefs(ctx).getString(CLAVE_DATOS, null);
        if (json == null) return null;
        try {
            return deJson(json);
        } catch (JSONException e) {
            return null;
        }
    }

    static synchronized EstadoWidget.Lectura lectura(Context ctx) {
        try {
            return EstadoWidget.Lectura.valueOf(prefs(ctx).getString(CLAVE_LECTURA, "NINGUNA"));
        } catch (IllegalArgumentException e) {
            return EstadoWidget.Lectura.NINGUNA;
        }
    }

    private static String aJson(EstadoWidget.Datos datos) throws JSONException {
        JSONArray tomas = new JSONArray();
        for (Toma toma : datos.tomas) {
            tomas.put(new JSONObject()
                    .put("id", toma.getId())
                    .put("medicamento", toma.getNombreMedicamento())
                    .put("cajon", toma.getCajon())
                    .put("hora", toma.getHora())
                    .put("horaLimite", toma.getHoraLimite()));
        }
        return new JSONObject()
                .put("uidSesion", datos.uidSesion)
                .put("uidPaciente", datos.uidPaciente)
                .put("nombrePaciente", datos.nombrePaciente)
                .put("fecha", datos.fecha)
                .put("actualizado", datos.actualizado)
                .put("tomas", tomas)
                .put("cerradas", new JSONArray(datos.cerradas))
                .toString();
    }

    private static EstadoWidget.Datos deJson(String json) throws JSONException {
        JSONObject raiz = new JSONObject(json);
        List<Toma> tomas = new ArrayList<>();
        JSONArray listaTomas = raiz.getJSONArray("tomas");
        for (int i = 0; i < listaTomas.length(); i++) {
            JSONObject t = listaTomas.getJSONObject(i);
            tomas.add(new Toma(t.getString("id"), null, texto(t, "medicamento"),
                    t.getInt("cajon"), texto(t, "hora"), texto(t, "horaLimite")));
        }
        Set<String> cerradas = new HashSet<>();
        JSONArray listaCerradas = raiz.getJSONArray("cerradas");
        for (int i = 0; i < listaCerradas.length(); i++) cerradas.add(listaCerradas.getString(i));

        return new EstadoWidget.Datos(raiz.getString("uidSesion"), raiz.getString("uidPaciente"),
                texto(raiz, "nombrePaciente"), raiz.getString("fecha"), raiz.getLong("actualizado"),
                tomas, cerradas);
    }

    /** put(clave, null) no guarda nada: aquí vuelve como null. */
    private static String texto(JSONObject objeto, String clave) throws JSONException {
        return objeto.isNull(clave) ? null : objeto.getString(clave);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
