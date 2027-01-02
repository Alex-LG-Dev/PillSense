package com.equipo5.pillsense;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Pestaña "Hoy": lista de tomas del usuario leída de Realtime Database, ordenada por hora. */
public class HoyFragment extends Fragment {

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    private DatabaseReference refTomas;
    private ValueEventListener escuchador;

    // Tomas ya marcadas hoy: registros/{uid}/{fecha}/{idToma}
    private DatabaseReference refRegistrosHoy;
    private ValueEventListener escuchadorRegistros;
    private final Set<String> tomadasHoy = new HashSet<>();
    private DataSnapshot ultimasTomas;

    // Comprueba cada 10 segundos si alguna toma ha llegado a su hora límite estando en pantalla
    private final Handler relojHandler = new Handler(Looper.getMainLooper());
    private final Runnable comprobadorCaducidad = new Runnable() {
        @Override
        public void run() {
            if (ultimasTomas != null && isAdded()) {
                mostrarTomas(ultimasTomas);
            }
            relojHandler.postDelayed(this, 10_000);
        }
    };

    private TomaAdapter adapter;
    private TextView tvSinTomas;
    private TextView tvFecha;
    private boolean invitado;   // T125: el familiar invitado solo mira

    public HoyFragment() {
        super(R.layout.fragment_hoy);
    }

    private static String hoy() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
    }

    private static String horaActual() {
        return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        invitado = Roles.esInvitado(requireContext());

        // Lista de tomas: RecyclerView con su adapter
        RecyclerView rvTomas = view.findViewById(R.id.rvTomas);
        rvTomas.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new TomaAdapter(new TomaAdapter.OnTomaListener() {
            @Override
            public void alTocarIcono(Toma toma, boolean marcarComoTomada) {
                if (invitado) return;   // T125
                marcar(toma.getId(), toma, marcarComoTomada);
            }

            @Override
            public void alTocarFila(Toma toma) {
                if (invitado) return;   // T125
                // Abre el formulario para editar esa toma
                Intent editar = new Intent(requireContext(), TomaActivity.class);
                editar.putExtra(TomaActivity.EXTRA_ID, toma.getId());
                startActivity(editar);
            }
        });
        rvTomas.setAdapter(adapter);
        tvSinTomas = view.findViewById(R.id.tvSinTomas);
        if (invitado) tvSinTomas.setText(R.string.invitado_sin_tomas);   // T125
        tvFecha = view.findViewById(R.id.tvFecha);

        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario != null) {
            String uidDatos = PacienteActivo.uidDatos(requireContext());

            refTomas = FirebaseDatabase.getInstance(DB_URL)
                    .getReference("tomas")
                    .child(uidDatos);

            // Se ejecuta al abrir la pestaña y cada vez que cambia una toma en Firebase
            escuchador = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot datos) {
                    ultimasTomas = datos;
                    mostrarTomas(datos);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    // T125: el cuidador le ha quitado el acceso
                    if (invitado && error.getCode() == DatabaseError.PERMISSION_DENIED) {
                        ultimasTomas = null;
                        if (getView() == null) return;
                        adapter.actualizar(new ArrayList<>(), new HashSet<>());
                        tvSinTomas.setText(R.string.invitado_sin_acceso);
                        tvSinTomas.setVisibility(View.VISIBLE);
                        return;
                    }
                    if (isAdded()) {
                        Toast.makeText(requireContext(), R.string.error_cargar_datos, Toast.LENGTH_LONG).show();
                    }
                }
            };

            // Lo que ya se ha tomado hoy, para pintar el estado de cada fila
            escuchadorRegistros = new ValueEventListener() {
                /*Estos registros los escribe la app al marcar una toma y, en el futuro,
                  el pastillero al abrir la tapa (ver T075)*/
                @Override
                public void onDataChange(@NonNull DataSnapshot datos) {
                    tomadasHoy.clear();
                    for (DataSnapshot hijo : datos.getChildren()) {
                        tomadasHoy.add(hijo.getKey());   // la clave es el id de la toma
                    }
                    if (ultimasTomas != null) mostrarTomas(ultimasTomas);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    Log.e("HoyFragment", "Registros: " + error.getMessage());
                }
            };
        }

        // Botón flotante: abre el formulario para crear una toma nueva
        view.findViewById(R.id.fabNuevaToma).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), TomaActivity.class)));
        // T125: el invitado no puede crear tomas
        if (invitado) view.findViewById(R.id.fabNuevaToma).setVisibility(View.GONE);
    }

    @Override
    public void onStart() {
        super.onStart();
        ponerFecha();
        if (refTomas == null) return;

        // Al entrar en la pantalla: empezamos a escuchar las tomas
        refTomas.orderByChild("hora").addValueEventListener(escuchador);

        // Y los registros de HOY (la fecha se calcula cada vez, por si ha cambiado el día)
        refRegistrosHoy = FirebaseDatabase.getInstance(DB_URL)
                .getReference("registros")
                .child(PacienteActivo.uidDatos(requireContext()))
                .child(hoy());
        refRegistrosHoy.addValueEventListener(escuchadorRegistros);

        // Arranca el comprobador en vivo de hora límite
        relojHandler.post(comprobadorCaducidad);

        Log.d("HoyFragment", "Escucha ACTIVADA");
    }

    @Override
    public void onStop() {
        relojHandler.removeCallbacks(comprobadorCaducidad);

        // Al salir de la pantalla: dejamos de escuchar
        if (refTomas != null) {
            refTomas.orderByChild("hora").removeEventListener(escuchador);
        }
        if (refRegistrosHoy != null) {
            refRegistrosHoy.removeEventListener(escuchadorRegistros);
        }
        Log.d("HoyFragment", "Escucha PARADA");
        super.onStop();
    }

    /** Pone la fecha de hoy en la cabecera, en automatico. */
    private void ponerFecha() {
        String fecha = new SimpleDateFormat("EEEE, d 'de' MMMM", Locale.forLanguageTag("es-ES"))
                .format(new Date());
        // Primera letra en mayus
        tvFecha.setText(fecha.substring(0, 1).toUpperCase() + fecha.substring(1));
    }

    private void mostrarTomas(DataSnapshot datos) {
        if (getView() == null) return;

        String ahora = horaActual();
        String uidDatos = PacienteActivo.uidDatos(requireContext());
        List<Toma> tomas = new ArrayList<>();

        for (DataSnapshot hijo : datos.getChildren()) {
            Toma toma = hijo.getValue(Toma.class);
            if (toma == null) continue;
            toma.setId(hijo.getKey());   // la clave del nodo es el id de la toma

            String horaLimite = toma.getHoraLimite();
            // >= 0: en cuanto el reloj alcanza la hora límite (ej. 17:13 >= 17:13), caduca
            if (horaLimite != null && horaLimite.length() == 5 && ahora.compareTo(horaLimite) >= 0) {
                String idToma = toma.getId();
                // T125: el invitado no guarda nada; ve la toma como olvidada hasta que pase al historial
                if (invitado) {
                    if (!tomadasHoy.contains(idToma)) tomas.add(toma);
                    continue;
                }
                if (idToma != null && uidDatos != null) {
                    DatabaseReference refReg = FirebaseDatabase.getInstance(DB_URL)
                            .getReference("registros")
                            .child(uidDatos)
                            .child(hoy())
                            .child(idToma);

                    // Guardamos los metadatos de la toma en el registro para que Historial la reconstruya al borrarse
                    Map<String, Object> datosRegistro = new HashMap<>();
                    datosRegistro.put("nombreMedicamento", toma.getNombreMedicamento());
                    datosRegistro.put("hora", toma.getHora());
                    datosRegistro.put("horaLimite", toma.getHoraLimite());
                    datosRegistro.put("cajon", toma.getCajon());
                    if (!tomadasHoy.contains(idToma)) {
                        datosRegistro.put("estado", "olvidada");
                    }

                    refReg.updateChildren(datosRegistro)
                            .addOnSuccessListener(unused -> {
                                if (refTomas != null) {
                                    refTomas.child(idToma).removeValue();
                                }
                            });
                    AlarmasToma.cancelarPospuesta(requireContext(), idToma);
                }
                continue;
            }

            tomas.add(toma);
        }

        // El adapter pinta las filas con su estado y color
        adapter.actualizar(tomas, tomadasHoy);
        tvSinTomas.setVisibility(tomas.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /**
     * Guarda (o borra) el registro de que esta toma se ha tomado hoy.
     * Escribe en el mismo sitio y con los mismos campos que la pantalla de aviso.
     */
    private void marcar(String idToma, Toma toma, boolean tomada) {
        if (idToma == null) return;
        String uidDatos = PacienteActivo.uidDatos(requireContext());
        if (uidDatos == null) return;

        DatabaseReference ref = FirebaseDatabase.getInstance(DB_URL)
                .getReference("registros").child(uidDatos).child(hoy()).child(idToma);

        if (!tomada) {
            ref.removeValue();
            return;
        }

        Map<String, Object> registro = new HashMap<>();
        registro.put("estado", "tomada");
        registro.put("horaReal", new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        registro.put("nombreMedicamento", toma.getNombreMedicamento());
        registro.put("hora", toma.getHora());
        registro.put("horaLimite", toma.getHoraLimite());
        registro.put("cajon", toma.getCajon());

        ref.setValue(registro)
                .addOnSuccessListener(r -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(),
                                toma.getNombreMedicamento() + " marcada como tomada",
                                Toast.LENGTH_SHORT).show();
                    }
                    // Ya está tomada: sobra el aviso que estuviera pendiente
                    AlarmasToma.cancelarPospuesta(requireContext(), idToma);
                })
                .addOnFailureListener(e -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(),
                                "No se ha podido guardar. Inténtalo otra vez",
                                Toast.LENGTH_LONG).show();
                    }
                });
    }
}