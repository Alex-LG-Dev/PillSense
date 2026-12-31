package com.equipo5.pillsense;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.core.content.ContextCompat;

/**
 * T128: Android avisa de que el móvil tiene poca batería, o de que ya se ha recuperado.
 * Se registra desde el código y no en el manifest: desde Android 8, BATTERY_LOW no llega a los
 * receptores del manifest. Con la App cerrada lo comprueba ComprobarBateriaWorker.
 */
public class BateriaBajaReceiver extends BroadcastReceiver {

    static void registrar(Context app) {
        IntentFilter filtro = new IntentFilter(Intent.ACTION_BATTERY_LOW);
        filtro.addAction(Intent.ACTION_BATTERY_OKAY);
        // Los avisos del sistema llegan igual; las demás Apps no pueden usar este receptor
        ContextCompat.registerReceiver(app, new BateriaBajaReceiver(), filtro,
                ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (Intent.ACTION_BATTERY_LOW.equals(intent.getAction())) {
            AvisoBateria.bateriaBaja(ctx);
        } else if (Intent.ACTION_BATTERY_OKAY.equals(intent.getAction())) {
            AvisoBateria.bateriaRecuperada(ctx);
        }
    }
}
