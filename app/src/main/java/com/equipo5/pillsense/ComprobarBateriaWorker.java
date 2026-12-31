package com.equipo5.pillsense;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** T128: mira la batería de vez en cuando, por si se quedó baja con la App cerrada. No usa Firebase. */
public class ComprobarBateriaWorker extends Worker {

    public ComprobarBateriaWorker(@NonNull Context ctx, @NonNull WorkerParameters parametros) {
        super(ctx, parametros);
    }

    @NonNull
    @Override
    public Result doWork() {
        AvisoBateria.comprobar(getApplicationContext());
        return Result.success();
    }
}
