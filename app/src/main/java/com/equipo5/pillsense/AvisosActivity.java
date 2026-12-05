package com.equipo5.pillsense;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.List;

/** Pantalla "Avisos" (T091): historial de avisos del pastillero del paciente elegido. */
public class AvisosActivity extends AppCompatActivity {

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    // Para no bajar meses de avisos de golpe
    private static final int MAXIMO_AVISOS = 200;

    private final List<Aviso> todos = new ArrayList<>();
    private String filtro = null;   // null = todos los tipos

    private AvisoAdapter adapter;
    private TextView tvSinAvisos;
    private Query consulta;
    private ValueEventListener escucha;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_avisos);
        BarraAcciones.configurar(this, R.string.avisos_titulo, true, 0);

        tvSinAvisos = findViewById(R.id.tvSinAvisos);
        RecyclerView lista = findViewById(R.id.listaAvisos);
        lista.setLayoutManager(new LinearLayoutManager(this));
        adapter = new AvisoAdapter();
        lista.setAdapter(adapter);

        // Cada chip lleva en el tag el tipo que filtra (el de "Todos" va vacío)
        ChipGroup filtros = findViewById(R.id.grupoFiltros);
        filtros.setOnCheckedStateChangeListener((grupo, marcados) -> {
            filtro = null;
            if (!marcados.isEmpty()) {
                Chip chip = grupo.findViewById(marcados.get(0));
                String tag = (String) chip.getTag();
                if (tag != null && !tag.isEmpty()) filtro = tag;
            }
            mostrar();
        });

        String uid = PacienteActivo.uidDatos(this);
        if (uid == null) {
            finish();
            return;
        }
        consulta = FirebaseDatabase.getInstance(DB_URL).getReference("avisos").child(uid)
                .orderByChild("momento").limitToLast(MAXIMO_AVISOS);
        escucha = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                todos.clear();
                // Firebase los da del más antiguo al más nuevo, así que meto cada uno al principio
                for (DataSnapshot hijo : datos.getChildren()) {
                    Aviso aviso = hijo.getValue(Aviso.class);
                    if (aviso != null) todos.add(0, aviso);
                }
                mostrar();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvSinAvisos.setText("No se han podido cargar los avisos");
                tvSinAvisos.setVisibility(View.VISIBLE);
            }
        };
    }

    // Escucho solo mientras la pantalla se ve, así los avisos nuevos salen solos
    @Override
    protected void onStart() {
        super.onStart();
        if (consulta != null) consulta.addValueEventListener(escucha);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (consulta != null) consulta.removeEventListener(escucha);
    }

    private void mostrar() {
        List<Aviso> visibles = new ArrayList<>();
        for (Aviso aviso : todos) {
            if (filtro == null || filtro.equals(aviso.tipo)) visibles.add(aviso);
        }
        adapter.actualizar(visibles);
        tvSinAvisos.setText(filtro == null ? "Todavía no hay avisos" : "No hay avisos de este tipo");
        tvSinAvisos.setVisibility(visibles.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
