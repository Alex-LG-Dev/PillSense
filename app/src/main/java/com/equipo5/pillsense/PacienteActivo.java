package com.equipo5.pillsense;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public final class PacienteActivo {

    private static final String PREFS = "PillSensePacienteActivo";

    private PacienteActivo() { }

    /** El cuidador elige con qué paciente trabajar. */
    public static void elegir(Context ctx, String uidPaciente, String nombre) {
        boolean cambia = uidPaciente != null && !uidPaciente.equals(uidElegido(ctx));
        prefs(ctx).edit()
                .putString("uid", uidPaciente)
                .putString("nombre", nombre)
                .apply();
        if (cambia) ProximaTomaWidget.pacienteCambiado(ctx);   // T130
    }


    public static String nombre(Context ctx) {
        return prefs(ctx).getString("nombre", null);
    }


    public static boolean hayElegido(Context ctx) {
        return prefs(ctx).getString("uid", null) != null;
    }

    /** Paciente que ha elegido el cuidador, o null si no ha elegido ninguno. */
    static String uidElegido(Context ctx) {
        return prefs(ctx).getString("uid", null);
    }

    /** Al cerrar sesión: que el siguiente que entre en este móvil no vea al paciente de otro. */
    public static void olvidar(Context ctx) {
        prefs(ctx).edit().clear().apply();
        ProximaTomaWidget.pacienteCambiado(ctx);   // T130: fuera del widget también
    }


    public static String uidDatos(Context ctx) {
        String uid = prefs(ctx).getString("uid", null);
        if (uid != null) return uid;
        FirebaseUser yo = FirebaseAuth.getInstance().getCurrentUser();
        return (yo != null) ? yo.getUid() : null;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}