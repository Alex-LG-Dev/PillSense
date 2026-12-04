package com.equipo5.pillsense;

import android.os.Bundle;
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
    }
}