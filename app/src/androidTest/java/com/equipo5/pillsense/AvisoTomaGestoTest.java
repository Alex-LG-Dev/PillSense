package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.firebase.auth.FirebaseAuth;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** T129: el gesto pospone el aviso una sola vez. Sin sesión, así que no manda nada a Firebase. */
@RunWith(AndroidJUnit4.class)
public class AvisoTomaGestoTest {

    private static final String ID = "toma_prueba_t129";

    private final Instrumentation instr = InstrumentationRegistry.getInstrumentation();
    private final Context ctx = instr.getTargetContext();

    @Before
    public void sinSesion() {
        // Con sesión, posponer mandaría la orden al pastillero de verdad
        assumeTrue(FirebaseAuth.getInstance().getCurrentUser() == null);
        AlarmasToma.cancelar(ctx, ID);
    }

    @After
    public void limpiar() {
        AlarmasToma.cancelar(ctx, ID);
    }

    private ActivityScenario<AvisoTomaActivity> abrir(boolean esAlarma) {
        return ActivityScenario.launch(new Intent(ctx, AvisoTomaActivity.class)
                .putExtra(AvisoTomaActivity.EXTRA_ID_TOMA, ID)
                .putExtra(AvisoTomaActivity.EXTRA_HORA, "00:00")
                .putExtra(AvisoTomaActivity.EXTRA_MEDICAMENTO, "Prueba")
                .putExtra(AvisoTomaActivity.EXTRA_CAJON, 1)
                .putExtra(AvisoTomaActivity.EXTRA_ES_ALARMA, esAlarma));
    }

    private boolean pospuesta() {
        return PendingIntent.getBroadcast(ctx, (ID + "_pospuesta").hashCode(),
                new Intent(ctx, AlarmaTomaReceiver.class),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE) != null;
    }

    private static void agitar(AvisoTomaActivity a) {
        long ms = SystemClock.elapsedRealtime() + 100;
        for (int t = 0; t < 3000; t += 20) {
            double x = t < 1500 ? 0 : 25 * Math.sin(2 * Math.PI * 4 * t / 1000);
            a.alMoverse((ms + t) * 1_000_000L, (float) x, 0, 9.81f);
        }
    }

    @Test
    public void agitarPosponeUnaVezYNoLaMarcaComoTomada() {
        Instrumentation.ActivityMonitor tomada =
                instr.addMonitor(TomaRegistradaActivity.class.getName(), null, false);
        try (ActivityScenario<AvisoTomaActivity> aviso = abrir(true)) {
            aviso.onActivity(a -> {
                assertEquals(View.VISIBLE, a.findViewById(R.id.tvGestoPosponer).getVisibility());
                agitar(a);
                assertTrue(a.isFinishing());
                assertTrue(pospuesta());

                // Ni seguir agitando ni tocar el botón a la vez la posponen otra vez
                AlarmasToma.cancelarPospuesta(ctx, ID);
                agitar(a);
                a.findViewById(R.id.btnRecordarLuego).performClick();
                assertFalse(pospuesta());
            });
            instr.waitForIdleSync();
            assertEquals(0, tomada.getHits());
        } finally {
            instr.removeMonitor(tomada);
        }
    }

    @Test
    public void sinAlarmaSonandoSoloFuncionaElBoton() {
        try (ActivityScenario<AvisoTomaActivity> aviso = abrir(false)) {
            aviso.onActivity(a -> {
                assertEquals(View.GONE, a.findViewById(R.id.tvGestoPosponer).getVisibility());
                agitar(a);
                assertFalse(a.isFinishing());
                assertFalse(pospuesta());

                a.findViewById(R.id.btnRecordarLuego).performClick();
                assertTrue(a.isFinishing());
                assertTrue(pospuesta());
            });
        }
    }

    @Test
    public void fueraDePrimerPlanoNoEscucha() {
        try (ActivityScenario<AvisoTomaActivity> aviso = abrir(true)) {
            aviso.moveToState(Lifecycle.State.STARTED);
            aviso.onActivity(a -> {
                agitar(a);
                assertFalse(a.isFinishing());
                assertFalse(pospuesta());
            });
        }
    }
}
