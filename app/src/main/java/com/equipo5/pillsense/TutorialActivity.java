package com.equipo5.pillsense;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.button.MaterialButton;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.List;

/**
 * Tutorial inicial y accesible desde el menú (T107):
 * explica paso a paso cómo vincular el pastillero y el uso de las 4 pestañas principales.
 */
public class TutorialActivity extends AppCompatActivity {

    private static final String PREFS_TUTORIAL = "PillSenseTutorial";
    private static final String CLAVE_VISTO = "tutorial_visto_";

    private static final String CLAVE_VISTO_PACIENTE = "tutorial_paciente_visto_";
    public static final String EXTRA_ES_PACIENTE = "es_paciente";

    private boolean esPaciente;

    private ViewPager2 vpTutorial;
    private LinearLayout indicadoresTutorial;
    private MaterialButton btnAnterior;
    private MaterialButton btnSiguiente;
    private final List<PasoTutorial> pasos = new ArrayList<>();

    /** Cuidador: comprueba si ya vio el tutorial; si no, lo lanza una sola vez. */
    public static void mostrarSiEsPrimeraVez(Context context) {
        mostrarSiEsPrimeraVez(context, false);
    }

    /** Lanza el tutorial (del paciente o del cuidador) solo la primera vez. */
    public static void mostrarSiEsPrimeraVez(Context context, boolean esPaciente) {
        if (Roles.esInvitado(context)) return;   // T125: el familiar no tiene tutorial
        String clave = claveVisto(esPaciente);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_TUTORIAL, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(clave, false)) {
            prefs.edit().putBoolean(clave, true).apply();
            context.startActivity(new Intent(context, TutorialActivity.class)
                    .putExtra(EXTRA_ES_PACIENTE, esPaciente));
        }
    }

    private static String claveVisto(boolean esPaciente) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String uid = (user != null) ? user.getUid() : "invitado";
        return (esPaciente ? CLAVE_VISTO_PACIENTE : CLAVE_VISTO) + uid;
    }

    /** Abre el tutorial manualmente desde el menú en cualquier momento. */
    public static void abrirManualmente(Context context) {
        context.startActivity(new Intent(context, TutorialActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tutorial);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets barras = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(barras.left, barras.top, barras.right, barras.bottom);
            return insets;
        });

        esPaciente = getIntent().getBooleanExtra(EXTRA_ES_PACIENTE, false);

        // Marcamos como visto por seguridad también al abrirse
        getSharedPreferences(PREFS_TUTORIAL, MODE_PRIVATE)
                .edit()
                .putBoolean(claveVisto(esPaciente), true)
                .apply();

        if (esPaciente) {
            cargarPasosPaciente();
        } else {
            cargarPasos();
        }

        vpTutorial = findViewById(R.id.vpTutorial);
        indicadoresTutorial = findViewById(R.id.indicadoresTutorial);
        btnAnterior = findViewById(R.id.btnAnteriorTutorial);
        btnSiguiente = findViewById(R.id.btnSiguienteTutorial);
        MaterialButton btnSaltar = findViewById(R.id.btnSaltarTutorial);

        if (esPaciente) {
            btnSiguiente.setTextSize(22);
            btnAnterior.setTextSize(22);
            btnSaltar.setTextSize(20);
        }

        vpTutorial.setAdapter(new PasosAdapter(pasos));
        dibujarIndicadores(0);
        actualizarBotones(0);

        vpTutorial.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                dibujarIndicadores(position);
                actualizarBotones(position);
            }
        });

        btnSaltar.setOnClickListener(v -> finish());

        btnAnterior.setOnClickListener(v -> {
            int actual = vpTutorial.getCurrentItem();
            if (actual > 0) {
                vpTutorial.setCurrentItem(actual - 1, true);
            }
        });

        btnSiguiente.setOnClickListener(v -> {
            int actual = vpTutorial.getCurrentItem();
            if (actual < pasos.size() - 1) {
                vpTutorial.setCurrentItem(actual + 1, true);
            } else {
                finish();
            }
        });
    }

    private void cargarPasos() {
        pasos.clear();

        // 1. Bienvenida
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_pastillero,
                "Bienvenido a PillSense",
                "Tu asistente para organizar la medicación diaria y conectarla con tu pastillero inteligente.",
                "En menos de un minuto aprenderás a vincular el pastillero y a moverte por las 4 pestañas de la aplicación."
        ));

        // 2. Vincular pastillero - Paso 1
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_pastillero,
                "Vincular pastillero (1/2)",
                "Enciende tu pastillero PillSense y asegúrate de que tiene conexión a Internet.",
                "1. Enchufa o enciende el pastillero.\n2. En su pantalla aparecerá un código de vinculación único.\n3. Ten ese código a mano para introducirlo en la App."
        ));

        // 3. Vincular pastillero - Paso 2
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_pastillero,
                "Vincular pastillero (2/2)",
                "Asocia el dispositivo a tu cuenta desde la pestaña «Pastillero».",
                "1. Entra en la pestaña «Pastillero» (abajo a la izquierda).\n2. Pulsa en «Vincular pastillero» e introduce el código.\n3. ¡Listo! Verás los 4 cajones sincronizados en tiempo real."
        ));

        // 4. Pestaña Hoy
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_hoy,
                "Pestaña «Hoy»",
                "Consulta de un vistazo qué pastilla toca ahora y todas las tomas pendientes del día.",
                "• Muestra la próxima toma con cuenta atrás y número de cajón.\n• Permite marcar una pastilla como tomada tocando su círculo.\n• Con el botón «+» puedes programar nuevas horas."
        ));

        // 5. Pestaña Pastillero
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_pastillero,
                "Pestaña «Pastillero»",
                "Controla el estado de los 4 cajones físicos (Mañana, Mediodía, Tarde y Noche).",
                "• Comprueba si el pastillero está conectado.\n• Verifica qué medicamento va en cada cajón.\n• Haz sonar el pastillero para localizarlo fácilmente."
        ));

        // 6. Pestaña Pastillas
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_pastillas,
                "Pestaña «Pastillas»",
                "Gestiona tu botiquín completo y las existencias disponibles de cada medicamento.",
                "• Añade nuevos medicamentos con su foto, dosis y cajón.\n• Revisa cuántas pastillas quedan antes de que se agoten."
        ));

        // 7. Pestaña Historial
        pasos.add(new PasoTutorial(
                R.drawable.ic_pestana_historial,
                "Pestaña «Historial»",
                "Revisa el cumplimiento del tratamiento por días y horas.",
                "• Gráfica diaria con tomas hechas y olvidadas.\n• Filtra por rango de fechas o estado.\n• Puedes volver a ver este tutorial cuando quieras desde el Menú."
        ));
    }
    /** Tutorial del paciente:  */
    private void cargarPasosPaciente() {
        pasos.clear();

        pasos.add(new PasoTutorial(R.drawable.ic_logo_pastilla,
                "¡Hola!",
                "Te enseñamos a usar la app.", ""));

        pasos.add(new PasoTutorial(R.drawable.ic_campana,
                "El móvil te avisará",
                "Abre el cajón que te diga y toma la pastilla.", ""));

        pasos.add(new PasoTutorial(R.drawable.ic_toma_hecha,
                "¿Ya la has tomado?",
                "Pulsa «Ya me la he tomado».", ""));

        pasos.add(new PasoTutorial(R.drawable.ic_toma_pendiente,
                "¿Ahora no puedes?",
                "Pulsa «Avísame en 5 minutos».", ""));

        pasos.add(new PasoTutorial(R.drawable.ic_telefono,
                "¿Necesitas ayuda?",
                "Pulsa «Pedir ayuda».", ""));
    }


    private void dibujarIndicadores(int seleccion) {
        indicadoresTutorial.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int alto = Math.round(8 * d);
        int margen = Math.round(4 * d);

        for (int i = 0; i < pasos.size(); i++) {
            View punto = new View(this);
            int ancho = (i == seleccion) ? Math.round(22 * d) : alto;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ancho, alto);
            params.setMargins(margen, 0, margen, 0);
            punto.setLayoutParams(params);
            punto.setBackgroundResource(R.drawable.punto_lleno);
            punto.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(
                    this, i == seleccion ? R.color.verde_menta : R.color.gris_pizarra)));
            indicadoresTutorial.addView(punto);
        }
    }

    private void actualizarBotones(int posicion) {
        btnAnterior.setVisibility(posicion == 0 ? View.INVISIBLE : View.VISIBLE);
        boolean esUltimo = (posicion == pasos.size() - 1);
        btnSiguiente.setText(esUltimo ? "¡Empezar!" : "Siguiente");
    }

    private static class PasoTutorial {
        final int iconoRes;
        final String titulo;
        final String descripcion;
        final String detalle;

        PasoTutorial(int iconoRes, String titulo, String descripcion, String detalle) {
            this.iconoRes = iconoRes;
            this.titulo = titulo;
            this.descripcion = descripcion;
            this.detalle = detalle;
        }
    }

    private class PasosAdapter extends RecyclerView.Adapter<PasosAdapter.PasoVH> {
        private final List<PasoTutorial> lista;

        PasosAdapter(List<PasoTutorial> lista) {
            this.lista = lista;
        }

        @NonNull
        @Override
        public PasoVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_tutorial_paso, parent, false);
            return new PasoVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull PasoVH holder, int position) {
            PasoTutorial p = lista.get(position);
            holder.tvEtiqueta.setText("PASO " + (position + 1) + " DE " + lista.size());
            holder.ivIcono.setImageResource(p.iconoRes);
            holder.tvTitulo.setText(p.titulo);
            holder.tvDescripcion.setText(p.descripcion);
            holder.tvDetalle.setText(p.detalle);

            if (esPaciente) {
                holder.tvTitulo.setTextSize(32);
                holder.tvDescripcion.setTextSize(26);
                holder.tvDescripcion.setTextColor(
                        ContextCompat.getColor(TutorialActivity.this, R.color.texto_principal));
                // Sin recuadro blanco: solo título y una frase
                holder.itemView.findViewById(R.id.cajaDetallePaso).setVisibility(View.GONE);
            }
        }

        @Override
        public int getItemCount() {
            return lista.size();
        }

        class PasoVH extends RecyclerView.ViewHolder {
            final TextView tvEtiqueta, tvTitulo, tvDescripcion, tvDetalle;
            final ImageView ivIcono;

            PasoVH(@NonNull View itemView) {
                super(itemView);
                tvEtiqueta = itemView.findViewById(R.id.tvEtiquetaPaso);
                ivIcono = itemView.findViewById(R.id.ivIconoPaso);
                tvTitulo = itemView.findViewById(R.id.tvTituloPaso);
                tvDescripcion = itemView.findViewById(R.id.tvDescripcionPaso);
                tvDetalle = itemView.findViewById(R.id.tvDetallePaso);
            }
        }
    }
}