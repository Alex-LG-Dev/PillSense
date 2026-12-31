package com.equipo5.pillsense;

import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.Transaction;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;


public class AvisoTomaActivity extends AppCompatActivity {


    public static final String EXTRA_ID_TOMA = "idToma";
    public static final String EXTRA_HORA = "hora";
    public static final String EXTRA_MEDICAMENTO = "medicamento";
    public static final String EXTRA_CAJON = "cajon";
    /** true si la abre una alarma que está sonando (y no la tarjeta de Inicio) */
    public static final String EXTRA_ES_ALARMA = "esAlarma";

    private static final String[] FRANJAS = {"Mañana", "Mediodía", "Tarde", "Noche"};

    // true = pospone 10 s para probar; false = 5 minutos (uso real).
    // Tiene que ir igual que MODO_PRUEBA del M5Stack para que vuelvan a sonar a la vez
    private static final boolean MODO_PRUEBA = true;
    private static final int SEGUNDOS_POSPONER = MODO_PRUEBA ? 10 : 5 * 60;

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    // Datos de la toma (se rellenan en onCreate y los usan los botones)
    private String idToma, hora, medicamento;
    private int cajon;

    // Ya se ha pospuesto o marcado como tomada: ni otro toque ni el sensor pueden repetirlo
    private boolean avisoAtendido;

    // T129: posponer agitando el móvil o poniéndolo boca abajo
    private SensorManager sensores;
    private Sensor acelerometro;   // null = no se escucha (no es una alarma o el móvil no tiene)
    private DetectorGestoPosponer detector;
    private final SensorEventListener escuchadorGesto = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            alMoverse(e.timestamp, e.values[0], e.values[1], e.values[2]);
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int precision) { }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Como un despertador: se ve encima de la pantalla de bloqueo y enciende la pantalla
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        setContentView(R.layout.activity_aviso_toma);


        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(false);

        int margen = Math.round(24 * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets barras = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(barras.left + margen, barras.top, barras.right + margen, barras.bottom);
            return insets;
        });

        // Datos de la toma
        idToma = getIntent().getStringExtra(EXTRA_ID_TOMA);
        hora = getIntent().getStringExtra(EXTRA_HORA);
        medicamento = getIntent().getStringExtra(EXTRA_MEDICAMENTO);
        cajon = getIntent().getIntExtra(EXTRA_CAJON, 0);

        ((TextView) findViewById(R.id.tvHoraAviso)).setText(hora);
        ((TextView) findViewById(R.id.tvNumeroCajonAviso)).setText(String.valueOf(cajon));
        ((TextView) findViewById(R.id.tvAbreCajon)).setText("Abre el cajón " + cajon);
        ((TextView) findViewById(R.id.tvFranjaAviso))
                .setText((cajon >= 1 && cajon <= 4) ? FRANJAS[cajon - 1] : "");
        ((TextView) findViewById(R.id.tvMedicamentoAviso)).setText(medicamento);

        Button btnTomada = findViewById(R.id.btnTomadaAviso);
        Button btnRecordar = findViewById(R.id.btnRecordarLuego);

        // ¿Ya es la hora? (igual que en Inicio: antes de la hora no se puede marcar como tomada)
        String ahora = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        boolean yaEsLaHora = hora != null && hora.compareTo(ahora) <= 0;

        if (yaEsLaHora) {
            btnTomada.setOnClickListener(v -> marcarComoTomada());
            btnRecordar.setOnClickListener(v -> recordarLuego());
            prepararGesto();
        } else {
            // Todavía no es la hora: solo informamos
            ((TextView) findViewById(R.id.tvEsHora)).setText("Tu próxima pastilla");
            btnTomada.setVisibility(View.GONE);
            btnRecordar.setText("Volver");
            btnRecordar.setOnClickListener(v -> finish());
        }


    }

    // ---------- T129: posponer con un gesto ----------

    private void prepararGesto() {
        if (idToma == null || !getIntent().getBooleanExtra(EXTRA_ES_ALARMA, false)) return;
        sensores = getSystemService(SensorManager.class);
        acelerometro = sensores == null ? null : sensores.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        // Sin acelerómetro no se ofrece el gesto: queda el botón, como siempre
        if (acelerometro != null) findViewById(R.id.tvGestoPosponer).setVisibility(View.VISIBLE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (acelerometro == null || avisoAtendido) return;
        detector = new DetectorGestoPosponer();   // de cero: no vale medio gesto de antes
        sensores.registerListener(escuchadorGesto, acelerometro, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    protected void onPause() {
        dejarDeEscuchar();   // al cerrar el aviso, apagar la pantalla o cambiar de App
        super.onPause();
    }

    private void dejarDeEscuchar() {
        detector = null;
        if (sensores != null) sensores.unregisterListener(escuchadorGesto);
    }

    void alMoverse(long nanos, float x, float y, float z) {
        if (detector != null && detector.procesar(nanos, x, y, z)) recordarLuego();
    }

    /** @return false si este aviso ya estaba atendido */
    private boolean atender() {
        if (avisoAtendido) return false;
        avisoAtendido = true;
        dejarDeEscuchar();
        return true;
    }

    private void marcarComoTomada() {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario == null || idToma == null) return;
        if (!atender()) return;

        String hoy = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        Map<String, Object> registro = new HashMap<>();
        registro.put("estado", "tomada");
        registro.put("horaReal", new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));

        // T082: con una transacción, para no pisar una toma que ya esté "tomada" (por ejemplo,
        // porque el pastillero la marcó al abrir la tapa): así se conserva su horaReal.
        // Si no estaba tomada, se guarda igual que antes.
        Context app = getApplicationContext();   // la pantalla se cierra antes de que conteste Firebase
        FirebaseDatabase.getInstance(DB_URL)
                .getReference("registros").child(usuario.getUid()).child(hoy).child(idToma)
                .runTransaction(new Transaction.Handler() {
                    @NonNull
                    @Override
                    public Transaction.Result doTransaction(@NonNull MutableData actual) {
                        if ("tomada".equals(actual.child("estado").getValue(String.class))) {
                            return Transaction.abort();
                        }
                        actual.setValue(registro);
                        return Transaction.success(actual);
                    }

                    @Override
                    public void onComplete(@Nullable DatabaseError error, boolean guardado,
                                           @Nullable DataSnapshot datos) {
                        if (error != null) {
                            Toast.makeText(app, "No se ha podido guardar. Inténtalo otra vez",
                                    Toast.LENGTH_LONG).show();
                        }
                        ProximaTomaWidget.pedirActualizacion(app);   // T130
                    }
                });

        // Ya está tomada: fuera el aviso de "5 minutos" y la notificación que haya en pantalla
        AlarmasToma.cancelarPospuesta(this, idToma);
        NotificationManagerCompat.from(this).cancel(idToma.hashCode());
        // el pastillero también deje de avisar
        enviarOrdenPastillero("silenciar", cajon);


        Intent intent = new Intent(this, TomaRegistradaActivity.class);
        intent.putExtra(TomaRegistradaActivity.EXTRA_MEDICAMENTO, medicamento);
        intent.putExtra(TomaRegistradaActivity.EXTRA_HORA, hora);
        startActivity(intent);
        finish();
    }

    private void recordarLuego() {
        if (!atender()) return;
        AlarmasToma.posponer(this, idToma, hora, medicamento, cajon, SEGUNDOS_POSPONER);
        enviarOrdenPastillero("posponer", cajon);   // T115: el pastillero también pospone
        NotificationManagerCompat.from(this).cancel(idToma.hashCode());
        Toast.makeText(this, MODO_PRUEBA ? "Te avisaremos en 10 segundos"
                : "Te avisaremos en 5 minutos", Toast.LENGTH_LONG).show();
        finish();
    }

    // T115: el paciente manda la orden a su propio pastillero
    // (desde el aviso y desde la pantalla principal del paciente).
    // orden: "posponer" (Avísame en 5 minutos) o "silenciar" (Ya me la he tomado)
    static void enviarOrdenPastillero(String orden, int cajon) {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario == null) return;
        enviarOrdenPastillero(usuario.getUid(), orden, cajon);
    }

    // T098: manda la orden al pastillero de un paciente concreto (el cuidador usa el uid de su paciente).
    // La pasarela la lee de ordenesPastillero/{uid} y la manda por MQTT a pillsense
    static void enviarOrdenPastillero(String uidPaciente, String orden, int cajon) {
        if (uidPaciente == null) return;

        Map<String, Object> datos = new HashMap<>();
        datos.put("orden", orden);
        datos.put("cajon", cajon);                     // para que el M5Stack compruebe que es la toma que suena (0 = prueba)
        datos.put("momento", ServerValue.TIMESTAMP);   // hora del servidor, para descartar órdenes viejas

        FirebaseDatabase.getInstance(DB_URL)
                .getReference("ordenesPastillero").child(uidPaciente)
                .setValue(datos)
                .addOnSuccessListener(v -> android.util.Log.d("PillSenseOrden", "Orden enviada: " + orden))
                .addOnFailureListener(e -> android.util.Log.e("PillSenseOrden", "No se pudo enviar la orden: " + e.getMessage()));
    }
}
