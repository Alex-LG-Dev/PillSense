package com.equipo5.pillsense;

import android.app.Application;

/** Arranca con la App, también cuando Android la despierta en segundo plano (FCM, alarmas, WorkManager). */
public class PillSenseApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        BateriaBajaReceiver.registrar(this);   // T128
    }
}
