package com.equipo5.pillsense;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.concurrent.TimeUnit;

/**
 * T128: avisa al cuidador de que su móvil tiene poca batería y podría perder avisos del pastillero.
 * Solo un aviso por cada bajada: no se repite hasta que la batería se recupera.
 * Todo se guarda en el móvil; aquí no se lee ni se escribe nada en Firebase.
 */
final class AvisoBateria {

    static final int ID_NOTIFICACION = "bateria_baja".hashCode();

    private static final String TAG = "PillSenseBateria";
    private static final String PREFS = "PillSenseBateria";
    private static final String CLAVE_CUIDADOR = "uidCuidador";
    private static final String CLAVE_AVISADO = "avisado";
    private static final String TRABAJO = "bateria_periodico";
    private static final long CADA_MINUTOS = 15;   // el mínimo que permite Android

    private AvisoBateria() { }

    // ===== Sesión =====

    /** La App acaba de leer el rol del usuario. Sin rol se le trata como cuidador, igual que en Navegacion. */
    static synchronized void rolLeido(Context ctx, String uid, String rol) {
        if (uid == null || !uid.equals(uidSesion())) return;   // ha cerrado sesión mientras se leía
        if ("paciente".equals(rol) || Roles.INVITADO.equals(rol)) {   // T125
            sesionCerrada(ctx);
            return;
        }
        if (!uid.equals(prefs(ctx).getString(CLAVE_CUIDADOR, null))) {
            prefs(ctx).edit().clear().putString(CLAVE_CUIDADOR, uid).commit();
        }
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(TRABAJO, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(ComprobarBateriaWorker.class, CADA_MINUTOS, TimeUnit.MINUTES)
                        .setInitialDelay(CADA_MINUTOS, TimeUnit.MINUTES)
                        .build());
        comprobar(ctx);   // puede que ya estuviera baja al entrar
    }

    /** Al cerrar sesión: ni aviso en pantalla ni comprobaciones pendientes. */
    static synchronized void sesionCerrada(Context ctx) {
        prefs(ctx).edit().clear().commit();
        WorkManager.getInstance(ctx).cancelUniqueWork(TRABAJO);
        NotificationManagerCompat.from(ctx).cancel(ID_NOTIFICACION);
    }

    // ===== Batería =====

    static synchronized void bateriaBaja(Context ctx) {
        String cuidador = prefs(ctx).getString(CLAVE_CUIDADOR, null);
        if (cuidador == null || !cuidador.equals(uidSesion())) return;
        if (prefs(ctx).getBoolean(CLAVE_AVISADO, false)) return;
        // Si no se ha podido enseñar no se da por avisado: se intentará en la próxima comprobación
        if (!mostrar(ctx)) return;
        prefs(ctx).edit().putBoolean(CLAVE_AVISADO, true).commit();
        Log.i(TAG, "Aviso de batería baja mostrado");
    }

    static synchronized void bateriaRecuperada(Context ctx) {
        if (!prefs(ctx).getBoolean(CLAVE_AVISADO, false)) return;
        prefs(ctx).edit().remove(CLAVE_AVISADO).commit();
        NotificationManagerCompat.from(ctx).cancel(ID_NOTIFICACION);
        Log.i(TAG, "Batería recuperada");
    }

    /** Mira la batería ahora mismo, sin esperar al aviso de Android. */
    static void comprobar(Context ctx) {
        // Con null no se registra nada: devuelve el último estado que ha publicado Android
        Intent bateria = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bateria == null) return;
        int nivel = bateria.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int escala = bateria.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int porcentaje = nivel < 0 || escala <= 0 ? -1 : nivel * 100 / escala;
        boolean enchufado = bateria.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        Boolean baja = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && bateria.hasExtra(BatteryManager.EXTRA_BATTERY_LOW)
                ? bateria.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false) : null;

        switch (EstadoBateria.calcular(porcentaje, enchufado, baja)) {
            case BAJA:
                bateriaBaja(ctx);
                break;
            case RECUPERADA:
                bateriaRecuperada(ctx);
                break;
            default:
                break;
        }
    }

    // ===== Notificación =====

    /** @return false si el usuario no deja enseñar notificaciones */
    private static boolean mostrar(Context ctx) {
        NotificationManagerCompat gestor = NotificationManagerCompat.from(ctx);
        boolean conPermiso = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        if (!conPermiso || !gestor.areNotificationsEnabled()) return false;

        Intent abrir = new Intent(ctx, PrincipalActivity.class);
        abrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent alPulsar = PendingIntent.getActivity(ctx, ID_NOTIFICACION, abrir,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String texto = ctx.getString(R.string.bateria_baja_texto);
        AlarmasToma.crearCanal(ctx);
        gestor.notify(ID_NOTIFICACION, new NotificationCompat.Builder(ctx, AlarmasToma.CANAL)
                .setSmallIcon(R.drawable.ic_campana)
                .setContentTitle(ctx.getString(R.string.bateria_baja_titulo))
                .setContentText(texto)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(texto))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(alPulsar)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build());
        return true;
    }

    private static String uidSesion() {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        return usuario != null ? usuario.getUid() : null;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}