package com.equipo5.pillsense;

//  pantalla del cuidador para invitar a un familiar

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;


public class InvitarFamiliarActivity extends AppCompatActivity {

    private EditText etCorreo;
    private LinearLayout listaInvitados;
    private TextView tvSinInvitados, tvPaciente;
    private FirebaseUser yo;
    private String uidPaciente, nombrePaciente;
    private DatabaseReference refInvitados;
    private ValueEventListener escucha;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_invitar_familiar);
        BarraAcciones.configurar(this, R.string.invitar_titulo, true, 0);

        yo = FirebaseAuth.getInstance().getCurrentUser();
        uidPaciente = PacienteActivo.hayElegido(this) ? PacienteActivo.uidDatos(this) : null;
        nombrePaciente = PacienteActivo.nombre(this);
        if (yo == null || uidPaciente == null || Roles.esInvitado(this)) {
            Toast.makeText(this, R.string.invitar_sin_paciente, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        etCorreo = findViewById(R.id.etCorreoInvitado);
        listaInvitados = findViewById(R.id.listaInvitados);
        tvSinInvitados = findViewById(R.id.tvSinInvitados);
        tvPaciente = findViewById(R.id.tvPacienteInvitar);
        tvPaciente.setText(getString(R.string.invitar_paciente, nombrePaciente != null ? nombrePaciente : "tu paciente"));

        findViewById(R.id.btnCrearInvitacion).setOnClickListener(v -> crearInvitacion());

        // Familiares que ya siguen a este paciente
        refInvitados = Bd.ref("usuarios").child(uidPaciente).child("invitados");
        escucha = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                mostrarInvitados(datos);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                tvSinInvitados.setText(R.string.error_cargar_datos);
            }
        };
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (refInvitados != null) refInvitados.addValueEventListener(escucha);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (refInvitados != null) refInvitados.removeEventListener(escucha);
    }

    private void crearInvitacion() {
        String correo = etCorreo.getText().toString().trim();
        if (!Patterns.EMAIL_ADDRESS.matcher(correo).matches()) {
            etCorreo.setError(getString(R.string.error_correo_no_valido));
            return;
        }
        String codigo = Invitaciones.nuevoCodigo();
        String miNombre = yo.getDisplayName() != null ? yo.getDisplayName() : "Tu familiar";

        Invitaciones.crear(codigo, uidPaciente, nombrePaciente, yo, miNombre, correo)
                .addOnSuccessListener(x -> {
                    etCorreo.setText("");
                    elegirComoEnviar(correo, codigo, miNombre);
                })
                .addOnFailureListener(e -> Toast.makeText(this,
                        R.string.invitar_error, Toast.LENGTH_LONG).show());
    }

    /** Correo (abre Gmail/Outlook con todo escrito) o compartir por otra app. */
    private void elegirComoEnviar(String correo, String codigo, String miNombre) {
        String asunto = getString(R.string.invitar_correo_asunto, miNombre);
        String cuerpo = getString(R.string.invitar_correo_cuerpo, miNombre,
                nombrePaciente != null ? nombrePaciente : "un familiar",
                Invitaciones.bonito(codigo), correo);

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.invitar_creada, Invitaciones.bonito(codigo)))
                .setMessage(R.string.invitar_como_enviar)
                .setPositiveButton(R.string.invitar_por_correo, (d, w) -> abrirCorreo(correo, asunto, cuerpo))
                .setNeutralButton(R.string.invitar_compartir, (d, w) -> compartir(asunto, cuerpo))
                .setNegativeButton(R.string.cerrar, null)
                .show();
    }

    private void abrirCorreo(String correo, String asunto, String cuerpo) {
        // "mailto:" hace que SOLO salgan apps de correo
        Intent correoIntent = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
        correoIntent.putExtra(Intent.EXTRA_EMAIL, new String[]{correo});
        correoIntent.putExtra(Intent.EXTRA_SUBJECT, asunto);
        correoIntent.putExtra(Intent.EXTRA_TEXT, cuerpo);
        try {
            startActivity(correoIntent);
        } catch (ActivityNotFoundException e) {
            // No hay app de correo: se comparte por otra app
            compartir(asunto, cuerpo);
        }
    }

    private void compartir(String asunto, String cuerpo) {
        Intent enviar = new Intent(Intent.ACTION_SEND);
        enviar.setType("text/plain");
        enviar.putExtra(Intent.EXTRA_SUBJECT, asunto);
        enviar.putExtra(Intent.EXTRA_TEXT, cuerpo);
        startActivity(Intent.createChooser(enviar, getString(R.string.invitar_compartir)));
    }

    private void mostrarInvitados(DataSnapshot datos) {
        listaInvitados.removeAllViews();
        for (DataSnapshot inv : datos.getChildren()) {
            String uidInvitado = inv.getKey();
            String nombre = inv.child("nombre").getValue(String.class);
            View fila = getLayoutInflater().inflate(R.layout.item_paciente_vinculado, listaInvitados, false);
            ((TextView) fila.findViewById(R.id.tvNombrePaciente)).setText(nombre != null ? nombre : "Familiar");
            fila.findViewById(R.id.btnQuitarPaciente).setOnClickListener(v ->
                    new AlertDialog.Builder(this)
                            .setTitle(getString(R.string.invitar_quitar_titulo, nombre))
                            .setMessage(R.string.invitar_quitar_mensaje)
                            .setPositiveButton(R.string.invitar_quitar, (d, w) ->
                                    refInvitados.child(uidInvitado).removeValue())
                            .setNegativeButton(R.string.cancelar, null)
                            .show());
            listaInvitados.addView(fila);
        }
        tvSinInvitados.setVisibility(datos.hasChildren() ? View.GONE : View.VISIBLE);
    }
}