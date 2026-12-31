package com.equipo5.pillsense;

//  recuerda el rol (paciente/cuidador/invitado) y si es admin

import android.content.Context;
import android.content.SharedPreferences;

public final class Roles {

    public static final String PACIENTE = "paciente";
    public static final String CUIDADOR = "cuidador";
    public static final String INVITADO = "invitado";

    private static final String PREFS = "PillSenseRol";

    private Roles() { }

    public static void guardar(Context ctx, String rol) {
        prefs(ctx).edit()
                .putString("rol", rol)
                .apply();
    }

    public static String rol(Context ctx) {
        return prefs(ctx).getString("rol", null);
    }

    public static boolean esInvitado(Context ctx) {
        return INVITADO.equals(rol(ctx));
    }



    /** Al cerrar sesión. */
    public static void olvidar(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
