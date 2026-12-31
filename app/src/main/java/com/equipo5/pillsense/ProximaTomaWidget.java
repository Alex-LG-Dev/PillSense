package com.equipo5.pillsense;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * T130: widget de la pantalla de inicio con la próxima toma de hoy.
 * Se actualiza al usar la App, cada 15 minutos con la App cerrada (ActualizarWidgetWorker)
 * y a la hora, al límite de cada toma y a medianoche (alarma propia, aparte de AlarmasToma).
 */
public class ProximaTomaWidget extends AppWidgetProvider {

    private static final String ACCION_REPINTAR = "com.equipo5.pillsense.REPINTAR_WIDGET";

    private static final String TRABAJO_AHORA = "widget_ahora";
    private static final String TRABAJO_PERIODICO = "widget_periodico";
    private static final String TRABAJO_CONEXION = "widget_conexion";
    private static final long CADA_MINUTOS = 15;   // el mínimo que permite Android

    // ===== Avisos de Android =====

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String accion = intent.getAction();
        if (ACCION_REPINTAR.equals(accion) || Intent.ACTION_TIME_CHANGED.equals(accion)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(accion)) {
            pintar(ctx);
            pedirActualizacion(ctx);
            return;
        }
        super.onReceive(ctx, intent);
    }

    @Override
    public void onEnabled(Context ctx) {
        pedirActualizacion(ctx);
    }

    // Al añadirlo, al encender el móvil y al actualizar la App. Solo repinta: si aquí se pidieran
    // datos, WorkManager podría volver a provocar este mismo aviso una y otra vez.
    @Override
    public void onUpdate(Context ctx, AppWidgetManager gestor, int[] ids) {
        pintar(ctx);
    }

    /** Se ha quitado el último widget: no queda nada guardado ni programado. */
    @Override
    public void onDisabled(Context ctx) {
        cancelarTodo(ctx);
        DatosWidget.borrar(ctx);
    }

    // ===== Lo que llama la App =====

    /** Vuelve a leer Firebase en segundo plano. No hace nada si no hay ningún widget puesto. */
    static void pedirActualizacion(Context ctx) {
        if (!hayWidgets(ctx) || uidSesion() == null) return;
        WorkManager trabajos = WorkManager.getInstance(ctx);
        trabajos.enqueueUniquePeriodicWork(TRABAJO_PERIODICO, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(ActualizarWidgetWorker.class, CADA_MINUTOS, TimeUnit.MINUTES)
                        .setInitialDelay(CADA_MINUTOS, TimeUnit.MINUTES)
                        .build());
        trabajos.enqueueUniqueWork(TRABAJO_AHORA, ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(ActualizarWidgetWorker.class).build());
    }

    /** Ha cambiado el paciente elegido: fuera los datos del anterior y a leer los del nuevo. */
    static void pacienteCambiado(Context ctx) {
        DatosWidget.borrar(ctx);
        pintar(ctx);
        pedirActualizacion(ctx);
    }

    /** Se llama justo después de cerrar la sesión: borra los datos y vacía el widget. */
    static void sesionCerrada(Context ctx) {
        DatosWidget.borrar(ctx);
        cancelarTodo(ctx);
        pintar(ctx);
    }

    /** Sin conexión: una lectura más en cuanto el móvil vuelva a tener red. */
    static void actualizarAlVolverLaConexion(Context ctx) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(TRABAJO_CONEXION, ExistingWorkPolicy.KEEP,
                new OneTimeWorkRequest.Builder(ActualizarWidgetWorker.class)
                        .setConstraints(new Constraints.Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setInputData(new Data.Builder()
                                .putBoolean(ActualizarWidgetWorker.REINTENTAR, true).build())
                        .build());
    }

    static boolean hayWidgets(Context ctx) {
        return ids(ctx).length > 0;
    }

    /** Día en el formato de registros/{uid}/{fecha}. */
    static String fecha(Date dia) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(dia);
    }

    // ===== Pintar =====

    /**
     * Pinta todos los widgets con lo guardado en el móvil. Va sincronizado y mira la sesión aquí
     * dentro: si se cierra sesión mientras otro hilo pinta, el último en pintar es el vacío.
     */
    static synchronized void pintar(Context ctx) {
        int[] ids = ids(ctx);
        if (ids.length == 0) return;

        Date ahora = new Date();
        String hora = new SimpleDateFormat("HH:mm", Locale.ROOT).format(ahora);
        EstadoWidget.Datos datos = DatosWidget.leer(ctx);
        EstadoWidget estado = EstadoWidget.calcular(uidSesion(), PacienteActivo.uidElegido(ctx), datos,
                DatosWidget.lectura(ctx), fecha(ahora), hora, ahora.getTime());

        AppWidgetManager.getInstance(ctx).updateAppWidget(ids, vistas(ctx, estado, datos));
        programarRepintado(ctx, estado, datos, hora, ahora.getTime());
    }

    static RemoteViews vistas(Context ctx, EstadoWidget estado, EstadoWidget.Datos datos) {
        RemoteViews vistas = new RemoteViews(ctx.getPackageName(), R.layout.widget_proxima_toma);
        boolean hayToma = estado.tipo == EstadoWidget.Tipo.TOMA;
        vistas.setViewVisibility(R.id.widgetToma, hayToma ? View.VISIBLE : View.GONE);
        vistas.setViewVisibility(R.id.widgetMensaje, hayToma ? View.GONE : View.VISIBLE);

        String titulo = ctx.getString(hayToma && estado.proxima.yaEsLaHora()
                ? R.string.widget_toma_pendiente : R.string.widget_nombre);
        // Al cuidador se le dice de quién es, pero solo si esos datos valen para esta sesión
        if (ensenaDatos(estado.tipo) && datos.nombrePaciente != null && !datos.nombrePaciente.trim().isEmpty()) {
            titulo = ctx.getString(R.string.widget_titulo_paciente, titulo,
                    datos.nombrePaciente.trim().split("\\s+")[0]);
        }
        vistas.setTextViewText(R.id.widgetTitulo, titulo);

        if (hayToma) {
            int cajon = estado.proxima.getCajon();
            vistas.setTextViewText(R.id.widgetHora, estado.proxima.getHora());
            vistas.setTextViewText(R.id.widgetMedicamento, EstadoWidget.medicamentos(
                    estado.proxima.getTomas(), ctx.getString(R.string.widget_sin_nombre)));
            vistas.setTextViewText(R.id.widgetCajon, cajon >= 1 && cajon <= 4
                    ? ctx.getString(R.string.widget_cajon, cajon)
                    : ctx.getString(R.string.widget_sin_cajon));
        } else {
            vistas.setTextViewText(R.id.widgetMensaje, ctx.getString(mensaje(estado.tipo)));
        }

        String pie = pie(ctx, estado, datos);
        vistas.setTextViewText(R.id.widgetPie, pie);
        vistas.setViewVisibility(R.id.widgetPie, pie.isEmpty() ? View.GONE : View.VISIBLE);

        // Al tocarlo se abre la App igual que desde su icono
        Intent abrir = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
        if (abrir != null) {
            vistas.setOnClickPendingIntent(R.id.widgetRaiz, PendingIntent.getActivity(ctx, 0, abrir,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        return vistas;
    }

    /** true si lo que se pinta sale de los datos guardados. */
    private static boolean ensenaDatos(EstadoWidget.Tipo tipo) {
        return tipo == EstadoWidget.Tipo.TOMA || tipo == EstadoWidget.Tipo.TERMINADO
                || tipo == EstadoWidget.Tipo.SIN_TOMAS;
    }

    private static int mensaje(EstadoWidget.Tipo tipo) {
        switch (tipo) {
            case SIN_SESION: return R.string.widget_sin_sesion;
            case SIN_PACIENTE: return R.string.widget_sin_paciente;
            case SIN_ACCESO: return R.string.widget_sin_acceso;
            case SIN_DATOS: return R.string.widget_sin_datos;
            case SIN_TOMAS: return R.string.widget_sin_tomas;
            case TERMINADO: return R.string.widget_terminado;
            default: return R.string.widget_cargando;
        }
    }

    /** Cuándo se leyeron los datos y si hay que desconfiar de ellos. */
    private static String pie(Context ctx, EstadoWidget estado, EstadoWidget.Datos datos) {
        if (!ensenaDatos(estado.tipo)) {
            return estado.sinConexion ? ctx.getString(R.string.widget_sin_conexion) : "";
        }
        String hora = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(datos.actualizado));
        if (estado.sinConexion) return ctx.getString(R.string.widget_pie_sin_conexion, hora);
        if (estado.desactualizado) return ctx.getString(R.string.widget_pie_viejo, hora);
        return ctx.getString(R.string.widget_pie_actualizado, hora);
    }

    // ===== Repintar cuando toca =====

    /** Una sola alarma, para el próximo momento en el que lo pintado deja de valer. */
    private static void programarRepintado(Context ctx, EstadoWidget estado, EstadoWidget.Datos datos,
                                           String hora, long ahora) {
        AlarmManager alarmas = ctx.getSystemService(AlarmManager.class);
        PendingIntent repintar = intentRepintar(ctx);
        if (estado.tipo == EstadoWidget.Tipo.SIN_SESION) {
            alarmas.cancel(repintar);
            return;
        }

        long cuando = momentoDeHoy(24 * 60);   // medianoche: cambia el día
        if (ensenaDatos(estado.tipo)) {
            int minuto = CalculadoraProximaToma.minutoProximoCambio(datos.tomas, datos.cerradas, hora);
            if (minuto >= 0) cuando = Math.min(cuando, momentoDeHoy(minuto));
            long caduca = datos.actualizado + EstadoWidget.MAX_SIN_ACTUALIZAR_MS;
            if (caduca > ahora) cuando = Math.min(cuando, caduca);
        }

        // RTC, sin despertar el móvil ni saltarse el reposo: con la pantalla apagada nadie ve el
        // widget, y así no gasta el cupo de las alarmas de las tomas (AlarmasToma)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmas.canScheduleExactAlarms()) {
            alarmas.set(AlarmManager.RTC, cuando, repintar);
        } else {
            alarmas.setExact(AlarmManager.RTC, cuando, repintar);
        }
    }

    private static long momentoDeHoy(int minutoDelDia) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, minutoDelDia / 60);   // 24 = las 00:00 de mañana
        c.set(Calendar.MINUTE, minutoDelDia % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static PendingIntent intentRepintar(Context ctx) {
        Intent intent = new Intent(ctx, ProximaTomaWidget.class).setAction(ACCION_REPINTAR);
        return PendingIntent.getBroadcast(ctx, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void cancelarTodo(Context ctx) {
        WorkManager trabajos = WorkManager.getInstance(ctx);
        trabajos.cancelUniqueWork(TRABAJO_AHORA);
        trabajos.cancelUniqueWork(TRABAJO_PERIODICO);
        trabajos.cancelUniqueWork(TRABAJO_CONEXION);
        ctx.getSystemService(AlarmManager.class).cancel(intentRepintar(ctx));
    }

    private static int[] ids(Context ctx) {
        return AppWidgetManager.getInstance(ctx)
                .getAppWidgetIds(new ComponentName(ctx, ProximaTomaWidget.class));
    }

    private static String uidSesion() {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        return usuario != null ? usuario.getUid() : null;
    }
}
