package com.equipo5.pillsense;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Gráfica de barras agrupadas por día (T102):
 * muestra las tomas hechas (verde_menta) y olvidadas (error_suave) de cada día del rango.
 */
public class GraficaHistorialView extends View {

    public static class PuntoDia {
        public final String etiqueta;
        public final int hechas;
        public final int olvidadas;

        public PuntoDia(String etiqueta, int hechas, int olvidadas) {
            this.etiqueta = etiqueta;
            this.hechas = hechas;
            this.olvidadas = olvidadas;
        }
    }

    private final List<PuntoDia> puntos = new ArrayList<>();

    private final Paint paintHechas = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintOlvidadas = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintEje = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintTexto = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintValor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rectBarra = new RectF();

    public GraficaHistorialView(Context context) {
        super(context);
        init(context);
    }

    public GraficaHistorialView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public GraficaHistorialView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float d = getResources().getDisplayMetrics().density;

        paintHechas.setColor(ContextCompat.getColor(context, R.color.verde_menta));
        paintHechas.setStyle(Paint.Style.FILL);

        paintOlvidadas.setColor(ContextCompat.getColor(context, R.color.error_suave));
        paintOlvidadas.setStyle(Paint.Style.FILL);

        paintEje.setColor(ContextCompat.getColor(context, R.color.texto_secundario));
        paintEje.setAlpha(60);
        paintEje.setStrokeWidth(1f * d);

        paintTexto.setColor(ContextCompat.getColor(context, R.color.texto_secundario));
        paintTexto.setTextSize(11f * d);
        paintTexto.setTextAlign(Paint.Align.CENTER);

        paintValor.setColor(ContextCompat.getColor(context, R.color.texto_principal));
        paintValor.setTextSize(10f * d);
        paintValor.setTextAlign(Paint.Align.CENTER);
        paintValor.setFakeBoldText(true);
    }

    public void setDatos(List<PuntoDia> nuevosPuntos) {
        puntos.clear();
        if (nuevosPuntos != null) {
            puntos.addAll(nuevosPuntos);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float d = getResources().getDisplayMetrics().density;
        float ancho = getWidth();
        float alto = getHeight();

        if (puntos.isEmpty() || ancho <= 0 || alto <= 0) return;

        float margenIzq = 26f * d;
        float margenDer = 10f * d;
        float margenSup = 20f * d;
        float margenInf = 26f * d;

        float altoUtil = alto - margenSup - margenInf;
        float anchoUtil = ancho - margenIzq - margenDer;
        if (altoUtil <= 0 || anchoUtil <= 0) return;

        int maxValor = 1;
        for (PuntoDia p : puntos) {
            if (p.hechas > maxValor) maxValor = p.hechas;
            if (p.olvidadas > maxValor) maxValor = p.olvidadas;
        }

        // Líneas guía horizontales (0, mitad y máximo)
        float yBase = margenSup + altoUtil;
        canvas.drawLine(margenIzq, yBase, ancho - margenDer, yBase, paintEje);
        canvas.drawLine(margenIzq, margenSup, ancho - margenDer, margenSup, paintEje);

        paintTexto.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("0", margenIzq - 6f * d, yBase + 4f * d, paintTexto);
        canvas.drawText(String.valueOf(maxValor), margenIzq - 6f * d, margenSup + 4f * d, paintTexto);
        paintTexto.setTextAlign(Paint.Align.CENTER);

        int n = puntos.size();
        float anchoGrupo = anchoUtil / n;
        float anchoBarra = Math.min(14f * d, anchoGrupo * 0.34f);
        float separacionBarras = 2f * d;
        float radio = 4f * d;

        // Si hay muchos días en el rango, espaciamos las etiquetas del eje X para que no se pisen
        int pasoEtiqueta = n <= 8 ? 1 : (int) Math.ceil(n / 7.0);

        for (int i = 0; i < n; i++) {
            PuntoDia p = puntos.get(i);
            float centroX = margenIzq + anchoGrupo * (i + 0.5f);

            // Barra izquierda: Hechas
            if (p.hechas > 0) {
                float hHechas = (p.hechas / (float) maxValor) * altoUtil;
                float izq = centroX - separacionBarras / 2f - anchoBarra;
                float top = yBase - hHechas;
                rectBarra.set(izq, top, izq + anchoBarra, yBase);
                canvas.drawRoundRect(rectBarra, radio, radio, paintHechas);
                if (n <= 10) {
                    canvas.drawText(String.valueOf(p.hechas), izq + anchoBarra / 2f, top - 4f * d, paintValor);
                }
            }

            // Barra derecha: Olvidadas
            if (p.olvidadas > 0) {
                float hOlv = (p.olvidadas / (float) maxValor) * altoUtil;
                float izq = centroX + separacionBarras / 2f;
                float top = yBase - hOlv;
                rectBarra.set(izq, top, izq + anchoBarra, yBase);
                canvas.drawRoundRect(rectBarra, radio, radio, paintOlvidadas);
                if (n <= 10) {
                    canvas.drawText(String.valueOf(p.olvidadas), izq + anchoBarra / 2f, top - 4f * d, paintValor);
                }
            }

            // Etiqueta del día
            if (i % pasoEtiqueta == 0 || i == n - 1) {
                canvas.drawText(p.etiqueta, centroX, yBase + 17f * d, paintTexto);
            }
        }
    }
}