package com.equipo5.pillsense;

import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;


public class PastilleroFragment extends Fragment {

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    // Cada cajón es una franja del día
    private static final String[] MOMENTOS = {"Mañana", "Mediodía", "Tarde", "Noche"};

    private final CajonAdapter adaptador = new CajonAdapter();


    private DatabaseReference refTomas, refMedicamentos;
    private ValueEventListener escuchadorTomas, escuchadorMedicamentos;
    private DataSnapshot ultimasTomas, ultimosMedicamentos;
    private TextView tvIdPastillero;
    // T099: temperatura y humedad de los cajones
    private DatabaseReference refIdPastillero, refSensores;
    private ValueEventListener escuchadorIdPastillero, escuchadorSensores;

    public PastilleroFragment() {
        super(R.layout.fragment_pastillero);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // RecyclerView en 2 columnas (2 filas de 2 cajones)
        RecyclerView rvCajones = view.findViewById(R.id.rvCajones);
        rvCajones.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        rvCajones.setAdapter(adaptador);

        // Mientras llegan los datos de Firebase se ven los 4 cajones vacíos
        adaptador.setCajones(crearCajonesVacios());

        // T098: hace sonar el pastillero del paciente (alarma de prueba, como el botón B del M5Stack)
        Button btnHacerSonar = view.findViewById(R.id.btnHacerSonar);
        btnHacerSonar.setOnClickListener(v -> {
            AvisoTomaActivity.enviarOrdenPastillero(
                    PacienteActivo.uidDatos(requireContext()), "probar", 0);
            Toast.makeText(requireContext(), "Haciendo sonar el pastillero…", Toast.LENGTH_SHORT).show();
        });
        // T095: el cuidador escribe el código que sale en la pantalla del pastillero
        view.findViewById(R.id.btnVincularPastillero).setOnClickListener(v -> pedirCodigoPastillero());
        tvIdPastillero = view.findViewById(R.id.tvIdPastillero);   // ← NUEVO

        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario == null) return;

        FirebaseDatabase db = FirebaseDatabase.getInstance(DB_URL);
        refTomas = db.getReference("tomas").child(PacienteActivo.uidDatos(requireContext()));
        refMedicamentos = db.getReference("medicamentos").child(PacienteActivo.uidDatos(requireContext()));

        // Cada vez que cambian las tomas o los medicamentos, se repintan los cajones
        escuchadorTomas = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                ultimasTomas = datos;
                actualizarCajones();
            }
        };
        escuchadorMedicamentos = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                ultimosMedicamentos = datos;
                actualizarCajones();
            }
        };
        refTomas.addValueEventListener(escuchadorTomas);
        refMedicamentos.addValueEventListener(escuchadorMedicamentos);

        // T095: ID del pastillero vinculado (o "Sin pastillero vinculado")
        cargarPastilleroVinculado();
        // T099: temperatura y humedad de cada cajón
        escucharSensores();
    }

    @Override
    public void onDestroyView() {
        // Dejamos de escuchar cuando la pestaña desaparece
        if (refTomas != null && escuchadorTomas != null) {
            refTomas.removeEventListener(escuchadorTomas);
        }
        if (refMedicamentos != null && escuchadorMedicamentos != null) {
            refMedicamentos.removeEventListener(escuchadorMedicamentos);
        }
        // T099
        if (refIdPastillero != null && escuchadorIdPastillero != null) {
            refIdPastillero.removeEventListener(escuchadorIdPastillero);
        }
        dejarDeEscucharSensores();
        super.onDestroyView();
    }

    /**
     * Ventanita para escribir el código de 6 números que sale en el pastillero (T095).
     */
    private void pedirCodigoPastillero() {
        EditText etCodigo = new EditText(requireContext());
        etCodigo.setInputType(InputType.TYPE_CLASS_NUMBER);
        etCodigo.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        etCodigo.setHint("123456");
        etCodigo.setTextSize(28);
        etCodigo.setGravity(Gravity.CENTER);

        // Un poco de margen a los lados para que no quede pegado al borde
        FrameLayout contenedor = new FrameLayout(requireContext());
        int margen = Math.round(24 * getResources().getDisplayMetrics().density);
        contenedor.setPadding(margen, 0, margen, 0);
        contenedor.addView(etCodigo);

        new AlertDialog.Builder(requireContext())
                .setTitle("Vincular pastillero")
                .setMessage("Escribe el código de 6 números que sale en la pantalla del pastillero.")
                .setView(contenedor)
                .setPositiveButton("Vincular", (dialogo, cual) ->
                        vincularPastillero(etCodigo.getText().toString()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /**
     * Busca el código en codigosPastillero. Si existe y no ha caducado, vincula ese
     * pastillero al paciente que se está viendo (T095).
     */
    private void vincularPastillero(String textoEscrito) {
        String codigo = textoEscrito.replace(" ", "").trim();
        if (codigo.length() != 6) {
            aviso("El código tiene que tener 6 números");
            return;
        }

        String uidPaciente = PacienteActivo.uidDatos(requireContext());
        if (uidPaciente == null) return;
        DatabaseReference db = FirebaseDatabase.getInstance(DB_URL).getReference();

        // ¿De qué pastillero es este código?
        db.child("codigosPastillero").child(codigo).get().addOnSuccessListener(datos -> {
            String pastilleroId = datos.child("pastilleroId").getValue(String.class);
            Long expira = datos.child("expira").getValue(Long.class);

            if (pastilleroId == null || expira == null) {
                aviso("Ese código no existe. Revisa los números.");
                return;
            }
            if (System.currentTimeMillis() > expira) {
                aviso("Ese código ha caducado. Mira el nuevo en el pastillero.");
                return;
            }

            // Guardamos todo a la vez: el pastillero sabe de quién es, el paciente sabe
            // qué pastillero tiene, y el código se borra para que no se pueda reutilizar
            Map<String, Object> cambios = new HashMap<>();
            // Guardamos también el código: las reglas comprueban con él que es válido
            Map<String, Object> vinculo = new HashMap<>();
            vinculo.put("uid", uidPaciente);
            vinculo.put("codigo", codigo);
            cambios.put("vinculosPastillero/" + pastilleroId, vinculo);
            cambios.put("usuarios/" + uidPaciente + "/pastillero", pastilleroId);
            cambios.put("codigosPastillero/" + codigo, null);

            db.updateChildren(cambios)
                    .addOnSuccessListener(x -> {
                        aviso("¡Pastillero vinculado!");
                        cargarPastilleroVinculado();   // para que se vea el ID nuevo
                    })
                    .addOnFailureListener(e -> aviso("No se ha podido vincular: " + e.getMessage()));
        }).addOnFailureListener(e -> aviso("No se ha podido leer el código: " + e.getMessage()));
    }
    /** Pone el ID del pastillero del paciente en la tarjeta, o "Sin pastillero vinculado". */
    private void cargarPastilleroVinculado() {
        String uidPaciente = PacienteActivo.uidDatos(requireContext());
        if (uidPaciente == null) return;

        FirebaseDatabase.getInstance(DB_URL).getReference("usuarios")
                .child(uidPaciente).child("pastillero").get()
                .addOnSuccessListener(datos -> {
                    if (!isAdded()) return;
                    String id = datos.getValue(String.class);
                    tvIdPastillero.setText(id != null ? "ID: " + id : "Sin pastillero vinculado");
                });
    }
    /**
     * T099: mira qué pastillero tiene el paciente (usuarios/{uid}/pastillero)
     * y escucha pastillerero-cajones. Si se vincula otro pastillero,
     * deja de escuchar el viejo y pasa al nuevo.
     */
    private void escucharSensores() {
        String uidPaciente = PacienteActivo.uidDatos(requireContext());
        if (uidPaciente == null) return;
        FirebaseDatabase db = FirebaseDatabase.getInstance(DB_URL);

        // Salta al empezar y cada vez que cambia una lectura
        escuchadorSensores = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                adaptador.setSensores(datos);
            }
        };

        refIdPastillero = db.getReference("usuarios").child(uidPaciente).child("pastillero");
        escuchadorIdPastillero = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                dejarDeEscucharSensores();
                String id = datos.getValue(String.class);
                if (id == null) {               // paciente sin pastillero vinculado
                    adaptador.setSensores(null);
                    return;
                }
                refSensores = db.getReference("pastilleros").child(id).child("cajones");
                refSensores.addValueEventListener(escuchadorSensores);
            }
        };
        refIdPastillero.addValueEventListener(escuchadorIdPastillero);
    }

    private void dejarDeEscucharSensores() {
        if (refSensores != null && escuchadorSensores != null) {
            refSensores.removeEventListener(escuchadorSensores);
        }
        refSensores = null;
    }

    private void aviso(String texto) {
        // isAdded(): por si el usuario ha cambiado de pestaña mientras llegaba la respuesta
        if (isAdded()) Toast.makeText(requireContext(), texto, Toast.LENGTH_LONG).show();
    }

    /**
     * Solo repinta cuando ya han llegado las tomas Y los medicamentos.
     */
    private void actualizarCajones() {
        if (ultimasTomas == null || ultimosMedicamentos == null) return;
        adaptador.setCajones(repartirEnCajones(ultimasTomas, ultimosMedicamentos));
    }

    /**
     * Los 4 cajones sin medicamentos.
     */
    private List<Cajon> crearCajonesVacios() {
        List<Cajon> cajones = new ArrayList<>();
        for (int i = 0; i < MOMENTOS.length; i++) {
            cajones.add(new Cajon(i + 1, MOMENTOS[i]));
        }
        return cajones;
    }

    /**
     * Mete en cada cajón los medicamentos de las tomas de ese cajón (sin repetir).
     */
    private List<Cajon> repartirEnCajones(DataSnapshot tomas, DataSnapshot medicamentos) {
        // 1. Medicamentos por id, para encontrar rápido la foto de cada toma
        Map<String, Medicamento> medPorId = new HashMap<>();
        for (DataSnapshot hijo : medicamentos.getChildren()) {
            Medicamento med = hijo.getValue(Medicamento.class);
            if (med != null) medPorId.put(hijo.getKey(), med);
        }

        // Recorremos las tomas y ponemos su medicamento en el cajón de la toma
        List<Cajon> cajones = crearCajonesVacios();
        List<Set<String>> yaPuestos = new ArrayList<>();
        for (int i = 0; i < 4; i++) yaPuestos.add(new HashSet<>());

        for (DataSnapshot hijo : tomas.getChildren()) {
            Toma toma = hijo.getValue(Toma.class);
            if (toma == null) continue;

            int numero = toma.getCajon();
            if (numero < 1 || numero > 4) continue;

            String idMed = toma.getIdMedicamento();
            // Si el medicamento ya está en este cajón (otra toma), no lo repetimos
            if (idMed == null || !yaPuestos.get(numero - 1).add(idMed)) continue;

            Medicamento med = medPorId.get(idMed);
            if (med == null) {
                // El medicamento se borró pero la toma sigue: lo enseñamos sin foto
                med = new Medicamento(idMed, toma.getNombreMedicamento(), "", null);
            }
            cajones.get(numero - 1).anadirMedicamento(med);
        }
        return cajones;
    }


    private abstract class EscuchadorFirebase implements ValueEventListener {
        @Override
        public void onCancelled(@NonNull DatabaseError error) {
            if (isAdded()) {
                Toast.makeText(requireContext(), error.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }
}