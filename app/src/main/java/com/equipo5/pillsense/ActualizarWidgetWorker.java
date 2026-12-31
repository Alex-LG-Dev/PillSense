package com.equipo5.pillsense;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** T130: lee las tomas de Firebase para el widget. SOLO LEE: aquí nunca se escribe ni se borra nada. */
public class ActualizarWidgetWorker extends Worker {

    /** true en el trabajo que espera a que vuelva la conexión: si falla, se repite. */
    static final String REINTENTAR = "reintentar";

    private static final String TAG = "PillSenseWidget";
    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";
    private static final int MAX_REINTENTOS = 5;
    private static final long ESPERA_SEGUNDOS = 20;

    // Firebase dice por .info/connected si de verdad está hablando con el servidor
    private volatile boolean conectado;

    public ActualizarWidgetWorker(@NonNull Context ctx, @NonNull WorkerParameters parametros) {
        super(ctx, parametros);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        if (!ProximaTomaWidget.hayWidgets(ctx)) return Result.success();

        int epoca = DatosWidget.epoca(ctx);
        EstadoWidget.Lectura lectura = leerYGuardar(ctx, epoca);
        if (lectura != EstadoWidget.Lectura.BIEN) DatosWidget.guardarFallo(ctx, epoca, lectura);
        ProximaTomaWidget.pintar(ctx);

        if (lectura != EstadoWidget.Lectura.SIN_CONEXION) return Result.success();
        if (getInputData().getBoolean(REINTENTAR, false)) {
            return getRunAttemptCount() < MAX_REINTENTOS ? Result.retry() : Result.success();
        }
        ProximaTomaWidget.actualizarAlVolverLaConexion(ctx);
        return Result.success();
    }

    private EstadoWidget.Lectura leerYGuardar(Context ctx, int epoca) {
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario == null) return EstadoWidget.Lectura.NINGUNA;
        String uid = usuario.getUid();

        FirebaseDatabase bd = FirebaseDatabase.getInstance(DB_URL);
        DatabaseReference refConexion = bd.getReference(".info/connected");
        ValueEventListener escuchaConexion = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                conectado = Boolean.TRUE.equals(datos.getValue(Boolean.class));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        refConexion.addValueEventListener(escuchaConexion);
        try {
            String rol = leer(bd.getReference("usuarios").child(uid).child("rol")).getValue(String.class);
            String uidPaciente = EstadoWidget.pacienteALeer(uid, rol, PacienteActivo.uidElegido(ctx));
            if (uidPaciente == null) return EstadoWidget.Lectura.SIN_PACIENTE;

            // Misma fecha que usa la App para los registros
            String hoy = ProximaTomaWidget.fecha(new Date());
            List<Toma> tomas = new ArrayList<>();
            for (DataSnapshot hijo : leer(bd.getReference("tomas").child(uidPaciente)).getChildren()) {
                Toma toma = hijo.getValue(Toma.class);
                if (toma == null) continue;
                toma.setId(hijo.getKey());
                tomas.add(toma);
            }
            Set<String> cerradas = new HashSet<>();
            for (DataSnapshot hijo : leer(bd.getReference("registros").child(uidPaciente).child(hoy))
                    .getChildren()) {
                cerradas.add(hijo.getKey());
            }
            // Con la App abierta Firebase puede contestar de memoria: sin conexión no es una lectura nueva
            if (!conectado) return EstadoWidget.Lectura.SIN_CONEXION;

            String nombre = uidPaciente.equals(uid) ? null : PacienteActivo.nombre(ctx);
            DatosWidget.guardar(ctx, epoca, new EstadoWidget.Datos(uid, uidPaciente, nombre, hoy,
                    System.currentTimeMillis(), tomas, cerradas));
            return EstadoWidget.Lectura.BIEN;
        } catch (TimeoutException e) {
            return EstadoWidget.Lectura.SIN_CONEXION;
        } catch (ExecutionException e) {
            return e.getCause() instanceof SinAcceso
                    ? EstadoWidget.Lectura.SIN_ACCESO : EstadoWidget.Lectura.ERROR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return EstadoWidget.Lectura.ERROR;
        } catch (RuntimeException e) {
            // Por ejemplo, una toma con un campo de otro tipo
            Log.e(TAG, "No se han podido leer las tomas: " + e.getClass().getSimpleName());
            return EstadoWidget.Lectura.ERROR;
        } finally {
            refConexion.removeEventListener(escuchaConexion);
        }
    }

    /** Lee un nodo una vez y espera la respuesta. */
    private DataSnapshot leer(DatabaseReference ref)
            throws ExecutionException, InterruptedException, TimeoutException {
        TaskCompletionSource<DataSnapshot> respuesta = new TaskCompletionSource<>();
        ValueEventListener escuchador = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                respuesta.trySetResult(datos);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                respuesta.trySetException(error.getCode() == DatabaseError.PERMISSION_DENIED
                        ? new SinAcceso() : error.toException());
            }
        };
        ref.addListenerForSingleValueEvent(escuchador);
        try {
            return Tasks.await(respuesta.getTask(), ESPERA_SEGUNDOS, TimeUnit.SECONDS);
        } finally {
            ref.removeEventListener(escuchador);
        }
    }

    private static final class SinAcceso extends Exception { }
}
