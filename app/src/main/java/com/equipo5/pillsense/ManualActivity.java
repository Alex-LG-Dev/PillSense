package com.equipo5.pillsense;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;


public class ManualActivity extends AppCompatActivity {


    public static final String EXTRA_ES_PACIENTE = "es_paciente";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_manual);
        BarraAcciones.configurar(this, R.string.manual_titulo, true, 0);

        boolean esPaciente = getIntent().getBooleanExtra(EXTRA_ES_PACIENTE, false);

        TextView tvIntro = findViewById(R.id.tvIntroManual);
        tvIntro.setText(esPaciente ? R.string.manual_intro_paciente : R.string.manual_intro_cuidador);
        if (!esPaciente) {
            pintarSecciones(R.array.manual_cuidador_titulos, R.array.manual_cuidador_textos);
        }
    }
    /** Añade una tarjeta desplegable por cada pareja título/texto. */
    private void pintarSecciones(int idTitulos, int idTextos) {
        String[] titulos = getResources().getStringArray(idTitulos);
        String[] textos = getResources().getStringArray(idTextos);
        LinearLayout contenedor = findViewById(R.id.contenedorSecciones);
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int i = 0; i < titulos.length; i++) {
            View seccion = inflater.inflate(R.layout.item_seccion_manual, contenedor, false);
            TextView tvTitulo = seccion.findViewById(R.id.tvTituloSeccion);
            TextView tvTexto = seccion.findViewById(R.id.tvTextoSeccion);
            ImageView ivFlecha = seccion.findViewById(R.id.ivFlechaSeccion);

            tvTitulo.setText(titulos[i]);
            tvTexto.setText(i < textos.length ? textos[i] : "");

            // Al tocar la cabecera se abre o se cierra, y la flecha gira
            seccion.findViewById(R.id.cabeceraSeccion).setOnClickListener(v -> {
                boolean abierta = tvTexto.getVisibility() == View.VISIBLE;
                tvTexto.setVisibility(abierta ? View.GONE : View.VISIBLE);
                ivFlecha.animate().rotation(abierta ? 90 : 270).setDuration(150).start();
            });

            contenedor.addView(seccion);
        }
    }
}