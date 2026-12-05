package com.equipo5.pillsense;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Dibuja el historial de tomas en un PDF (T103).
 *
 * Usa PdfDocument, que viene con Android, así que no hace falta ninguna librería.
 * No consulta Firebase ni calcula estados: recibe una foto fija de los datos
 * ({@link Datos}) que prepara HistorialFragment con su misma lógica, para que el PDF
 * diga exactamente lo mismo que la pantalla.
 *
 * Orden del informe: cabecera, datos del paciente y filtros, resumen del periodo,
 * gráfica diaria (la de la T102, con los mismos puntos) y detalle de las tomas.
 *
 * La gráfica se dibuja en vectorial, en bloques de como mucho 14 días con la misma
 * escala, para que en rangos largos no se apriete ni se pierda ningún día. Las filas de
 * la tabla tienen alto variable: el nombre del medicamento se parte en varias líneas en
 * lugar de cortarse. Primero se mide todo, luego se reparte en páginas y al final se
 * dibuja (así se sabe el total para el "Página X de Y").
 */
public class GeneradorPdfHistorial {

    // Página A4 en puntos (1/72 de pulgada)
    static final int ANCHO_PAGINA = 595;
    static final int ALTO_PAGINA = 842;
    private static final int MARGEN = 40;
    private static final int ANCHO_UTIL = ANCHO_PAGINA - 2 * MARGEN;   // 515

    // Cabecera de la primera página
    private static final int ALTO_BANDA = 78;
    private static final int ALTO_LINEA_DATO = 18;
    private static final int ALTO_TITULO_RESUMEN = 18;
    private static final int ALTO_RESUMEN = 54;

    // Gráfica
    static final int DIAS_POR_BLOQUE = 14;
    private static final int ALTO_TITULO_GRAFICA = 26;
    private static final int ALTO_BLOQUE = 128;
    private static final int SEPARACION_BLOQUES = 8;
    private static final int ALTO_NOTA_GRAFICA = 30;

    // Tabla. Los anchos de las columnas suman ANCHO_UTIL
    private static final String[] TITULOS = {"Fecha", "Hora", "Medicamento", "Cajón", "Estado", "Hora real"};
    private static final int[] ANCHOS = {88, 44, 190, 44, 90, 59};
    private static final int COL_ESTADO = 4;
    private static final int ALTO_TITULO_TABLA = 24;
    private static final int ALTO_CABECERA_TABLA = 22;

    private static final int RELLENO_CELDA = 6;    // a izquierda y derecha del texto
    private static final int RELLENO_FILA = 6;     // arriba y abajo del texto
    private static final int ALTO_PIE = 28;
    private static final int TAM_PUNTO = 7;        // punto de color del estado
    private static final int MAX_LINEAS_CELDA = 8; // por si alguien escribe un nombre larguísimo

    /** Una toma del informe, ya con el estado calculado. */
    public static final class Fila {
        // Cómo se pinta el punto del estado
        public static final int TOMADA = 1, TARDE = 2, PENDIENTE = 3, OLVIDADA = 4;

        final String fecha, hora, medicamento, cajon, estado, horaReal;
        final int tipo;

        public Fila(String fecha, String hora, String medicamento, String cajon,
                    String estado, String horaReal, int tipo) {
            this.fecha = fecha;
            this.hora = hora;
            this.medicamento = medicamento;
            this.cajon = cajon;
            this.estado = estado;
            this.horaReal = horaReal;
            this.tipo = tipo;
        }
    }

    /**
     * Todo lo que sale en el PDF, copiado en el momento de exportar. Así, aunque después
     * cambie el filtro o el paciente, el PDF no mezcla datos.
     */
    public static final class Datos {
        final String uidPaciente;      // no se imprime: sirve para comprobar de quién son los datos
        final String nombrePaciente;   // puede ser null
        final String claveDesde, claveHasta;
        final String periodo, filtro, generado;
        final int tomadas, olvidadas, total;
        final List<GraficaHistorialView.PuntoDia> puntos;   // un punto por día del rango
        final List<Fila> filas;

        public Datos(String uidPaciente, String nombrePaciente, String claveDesde, String claveHasta,
                     String periodo, String filtro, String generado,
                     int tomadas, int olvidadas, int total,
                     List<GraficaHistorialView.PuntoDia> puntos, List<Fila> filas) {
            this.uidPaciente = uidPaciente;
            this.nombrePaciente = nombrePaciente;
            this.claveDesde = claveDesde;
            this.claveHasta = claveHasta;
            this.periodo = periodo;
            this.filtro = filtro;
            this.generado = generado;
            this.tomadas = tomadas;
            this.olvidadas = olvidadas;
            this.total = total;
            this.puntos = Collections.unmodifiableList(new ArrayList<>(puntos));
            this.filas = Collections.unmodifiableList(new ArrayList<>(filas));
        }

        public int numeroDeFilas() { return filas.size(); }

        /** Nombre del archivo: solo fechas, sin el nombre del paciente. */
        public String nombreArchivo() {
            return "PillSense_historial_" + claveDesde + "_" + claveHasta + ".pdf";
        }
    }

    // Colores y letras: se sacan en el hilo principal y luego se dibuja en otro hilo
    private final int azul, azulNoche, verde, rojo, gris, texto, textoSecundario, niebla, blanco;
    private final Typeface normal, negrita;

    public GeneradorPdfHistorial(Context ctx) {
        // El PDF siempre en claro, aunque el móvil esté en modo oscuro
        Configuration claro = new Configuration(ctx.getResources().getConfiguration());
        claro.uiMode = (claro.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        Context c = ctx.createConfigurationContext(claro);

        azul = ContextCompat.getColor(c, R.color.azul_pillsense);
        azulNoche = ContextCompat.getColor(c, R.color.azul_noche);
        // Hechas en verde y olvidadas en rojo, igual que la gráfica de la T102.
        // En la tabla se usa el mismo rojo para que todo el informe cuadre.
        verde = ContextCompat.getColor(c, R.color.verde_menta);
        rojo = ContextCompat.getColor(c, R.color.error_suave);
        gris = ContextCompat.getColor(c, R.color.pestana_inactiva);
        texto = ContextCompat.getColor(c, R.color.texto_principal);
        textoSecundario = ContextCompat.getColor(c, R.color.texto_secundario);
        niebla = ContextCompat.getColor(c, R.color.fondo_tarjeta);
        blanco = ContextCompat.getColor(c, R.color.white);

        // La misma letra que la App; si no se puede cargar, la del sistema
        Typeface n = null, b = null;
        try {
            n = ResourcesCompat.getFont(c, R.font.atkinson_hyperlegible_regular);
            b = ResourcesCompat.getFont(c, R.font.atkinson_hyperlegible_bold);
        } catch (Exception ignorada) {
            // se usa la letra por defecto
        }
        normal = n != null ? n : Typeface.SANS_SERIF;
        negrita = b != null ? b : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
    }

    // ------------------------------------------------------------- generar

    /**
     * Escribe el PDF en la salida indicada. No cierra la salida.
     * Puede tardar con rangos largos: llamarlo fuera del hilo principal.
     */
    public void escribir(Datos datos, OutputStream salida) throws IOException {
        TextPaint pCelda = pintura(normal, 9.5f, texto);
        TextPaint pCabecera = pintura(negrita, 9.5f, blanco);

        // 1. Bloques de la gráfica: como mucho 14 días cada uno, todos con la misma escala
        List<int[]> bloques = trocearEnBloques(datos.puntos.size(), DIAS_POR_BLOQUE);
        int huecos = Math.min(datos.puntos.size(), DIAS_POR_BLOQUE);
        int maximo = 1;
        for (GraficaHistorialView.PuntoDia p : datos.puntos) {
            maximo = Math.max(maximo, Math.max(p.hechas, p.olvidadas));
        }

        // 2. Medir cada fila de la tabla
        List<StaticLayout[]> capas = new ArrayList<>(datos.filas.size());
        int[] altosFila = new int[datos.filas.size()];
        for (int i = 0; i < datos.filas.size(); i++) {
            Fila f = datos.filas.get(i);
            String[] valores = {f.fecha, f.hora, f.medicamento, f.cajon, f.estado, f.horaReal};
            StaticLayout[] fila = new StaticLayout[valores.length];
            int alto = 0;
            for (int col = 0; col < valores.length; col++) {
                int ancho = ANCHOS[col] - 2 * RELLENO_CELDA - (col == COL_ESTADO ? TAM_PUNTO + 5 : 0);
                fila[col] = capa(valores[col], pCelda, ancho);
                alto = Math.max(alto, fila[col].getHeight());
            }
            capas.add(fila);
            altosFila[i] = alto + 2 * RELLENO_FILA;
        }

        // 3. Todo lo que va después de la cabecera, en orden: bloques de la gráfica y filas.
        //    El título de la gráfica va pegado al primer bloque, la nota al último y el
        //    título de la tabla a la primera fila, para que nunca se queden solos.
        int nBloques = bloques.size();
        int nElementos = nBloques + datos.filas.size();
        int[] altos = new int[nElementos];
        boolean[] esFila = new boolean[nElementos];
        for (int b = 0; b < nBloques; b++) {
            altos[b] = ALTO_BLOQUE + SEPARACION_BLOQUES
                    + (b == 0 ? ALTO_TITULO_GRAFICA : 0)
                    + (b == nBloques - 1 ? ALTO_NOTA_GRAFICA : 0);
        }
        for (int f = 0; f < datos.filas.size(); f++) {
            altos[nBloques + f] = altosFila[f] + (f == 0 ? ALTO_TITULO_TABLA : 0);
            esFila[nBloques + f] = true;
        }

        // 4. Repartir en páginas
        int finContenido = ALTO_PAGINA - MARGEN - ALTO_PIE;
        List<Integer> inicios = repartirEnPaginas(altos, esFila, ALTO_CABECERA_TABLA,
                finContenido - inicioContenidoPrimeraPagina(datos),
                finContenido - inicioContenidoResto());

        // 5. Dibujar
        PdfDocument documento = new PdfDocument();
        try {
            for (int p = 0; p < inicios.size(); p++) {
                PdfDocument.PageInfo info =
                        new PdfDocument.PageInfo.Builder(ANCHO_PAGINA, ALTO_PAGINA, p + 1).create();
                PdfDocument.Page pagina = documento.startPage(info);
                Canvas lienzo = pagina.getCanvas();

                int y = (p == 0) ? dibujarCabeceraPrimeraPagina(lienzo, datos)
                                 : dibujarCabeceraResto(lienzo, datos);
                boolean cabeceraTablaPuesta = false;

                int desde = inicios.get(p);
                int hasta = (p + 1 < inicios.size()) ? inicios.get(p + 1) : nElementos;
                for (int i = desde; i < hasta; i++) {
                    if (i < nBloques) {
                        dibujarElementoGrafica(lienzo, y, i, nBloques, bloques.get(i),
                                datos.puntos, huecos, maximo);
                        y += altos[i];
                    } else {
                        int f = i - nBloques;
                        if (f == 0) {
                            String titulo = "Detalle de las tomas (" + datos.filas.size() + ")";
                            lienzo.drawText(titulo, MARGEN, y + 16, pintura(negrita, 12, texto));
                            y += ALTO_TITULO_TABLA;
                        }
                        // La cabecera de la tabla se repite en cada página con filas
                        if (!cabeceraTablaPuesta) {
                            y = dibujarCabeceraTabla(lienzo, y, pCabecera);
                            cabeceraTablaPuesta = true;
                        }
                        dibujarFila(lienzo, y, altosFila[f], capas.get(f), datos.filas.get(f), f % 2 == 1);
                        y += altosFila[f];
                    }
                }

                dibujarPie(lienzo, p + 1, inicios.size());
                documento.finishPage(pagina);
            }
            documento.writeTo(salida);
        } finally {
            documento.close();
        }
    }

    /**
     * Reparte elementos de alto conocido en páginas. Devuelve el elemento con el que
     * empieza cada página. Los marcados como fila de tabla necesitan además la cabecera
     * de la tabla en la página donde está la primera fila de esa página. Cada página lleva
     * al menos un elemento, aunque no quepa, para no quedarse en bucle. Sin elementos
     * devuelve una sola página.
     */
    static List<Integer> repartirEnPaginas(int[] altos, boolean[] esFila, int altoCabeceraTabla,
                                           int espacioPrimera, int espacioResto) {
        List<Integer> inicios = new ArrayList<>();
        inicios.add(0);
        int libre = espacioPrimera;
        int enPagina = 0;
        boolean cabeceraPuesta = false;
        for (int i = 0; i < altos.length; i++) {
            int necesita = altos[i] + (esFila[i] && !cabeceraPuesta ? altoCabeceraTabla : 0);
            if (necesita > libre && enPagina > 0) {
                inicios.add(i);
                libre = espacioResto;
                enPagina = 0;
                cabeceraPuesta = false;
                necesita = altos[i] + (esFila[i] ? altoCabeceraTabla : 0);
            }
            libre -= necesita;
            if (esFila[i]) cabeceraPuesta = true;
            enPagina++;
        }
        return inicios;
    }

    /** Lo mismo, para elementos sin cabecera (por ejemplo, solo filas ya medidas). */
    static List<Integer> repartirEnPaginas(int[] altos, int espacioPrimera, int espacioResto) {
        return repartirEnPaginas(altos, new boolean[altos.length], 0, espacioPrimera, espacioResto);
    }

    /**
     * Parte los días del rango en bloques seguidos de como mucho maxPorBloque días.
     * Cada bloque es {primer día, día siguiente al último}. Ningún día se queda fuera.
     */
    static List<int[]> trocearEnBloques(int dias, int maxPorBloque) {
        List<int[]> bloques = new ArrayList<>();
        for (int inicio = 0; inicio < dias; inicio += maxPorBloque) {
            bloques.add(new int[]{inicio, Math.min(dias, inicio + maxPorBloque)});
        }
        return bloques;
    }

    // ------------------------------------------------------------- cabeceras

    /** Dónde empieza el contenido en la primera página (depende de si hay nombre de paciente). */
    private int inicioContenidoPrimeraPagina(Datos datos) {
        // Tiene que cuadrar con dibujarCabeceraPrimeraPagina()
        int lineasInfo = datos.nombrePaciente != null ? 3 : 2;
        return ALTO_BANDA + 22 + lineasInfo * ALTO_LINEA_DATO + 12
                + ALTO_TITULO_RESUMEN + ALTO_RESUMEN + 16;
    }

    private int inicioContenidoResto() {
        return MARGEN + 40;
    }

    private int dibujarCabeceraPrimeraPagina(Canvas lienzo, Datos datos) {
        Paint fondo = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Banda azul con el nombre de la App
        fondo.setColor(azul);
        lienzo.drawRect(0, 0, ANCHO_PAGINA, ALTO_BANDA, fondo);
        lienzo.drawText("PillSense", MARGEN, 40, pintura(negrita, 24, blanco));
        lienzo.drawText("Historial de tomas", MARGEN, 60, pintura(normal, 12, blanco));
        TextPaint pGenerado = pintura(normal, 9, blanco);
        pGenerado.setTextAlign(Paint.Align.RIGHT);
        lienzo.drawText("Generado el " + datos.generado, ANCHO_PAGINA - MARGEN, 60, pGenerado);

        // Datos del informe
        int y = ALTO_BANDA + 22;
        if (datos.nombrePaciente != null) {
            y = dibujarDato(lienzo, y, "Paciente", datos.nombrePaciente);
        }
        y = dibujarDato(lienzo, y, "Periodo", datos.periodo);
        y = dibujarDato(lienzo, y, "Estado", datos.filtro);
        y += 12;

        // Resumen del periodo, como la tarjeta azul de la pantalla. Cuenta todas las
        // tomas del rango aunque haya un filtro de estado, y así lo dice el título.
        lienzo.drawText("Resumen del periodo (todas las tomas)", MARGEN, y + 12, pintura(negrita, 11, texto));
        y += ALTO_TITULO_RESUMEN;

        fondo.setColor(niebla);
        lienzo.drawRoundRect(new RectF(MARGEN, y, ANCHO_PAGINA - MARGEN, y + ALTO_RESUMEN), 10, 10, fondo);
        int porcentaje = datos.total == 0 ? 0 : Math.round(datos.tomadas * 100f / datos.total);
        int anchoBloque = ANCHO_UTIL / 3;
        dibujarResumen(lienzo, MARGEN, y, anchoBloque, porcentaje + "%", "de cumplimiento");
        dibujarResumen(lienzo, MARGEN + anchoBloque, y, anchoBloque,
                datos.tomadas + " de " + datos.total, "tomas hechas");
        dibujarResumen(lienzo, MARGEN + 2 * anchoBloque, y, anchoBloque,
                String.valueOf(datos.olvidadas), datos.olvidadas == 1 ? "olvidada" : "olvidadas");
        y += ALTO_RESUMEN + 16;
        return y;
    }

    /** "Paciente: Ana López", con la etiqueta en negrita. Devuelve la y siguiente. */
    private int dibujarDato(Canvas lienzo, int y, String etiqueta, String valor) {
        TextPaint pEtiqueta = pintura(negrita, 10.5f, texto);
        TextPaint pValor = pintura(normal, 10.5f, texto);
        String textoEtiqueta = etiqueta + ": ";
        float anchoEtiqueta = pEtiqueta.measureText(textoEtiqueta);
        lienzo.drawText(textoEtiqueta, MARGEN, y + 12, pEtiqueta);
        CharSequence recortado = TextUtils.ellipsize(valor, pValor,
                ANCHO_UTIL - anchoEtiqueta, TextUtils.TruncateAt.END);
        lienzo.drawText(recortado.toString(), MARGEN + anchoEtiqueta, y + 12, pValor);
        return y + ALTO_LINEA_DATO;
    }

    private void dibujarResumen(Canvas lienzo, int x, int y, int ancho, String cifra, String texto) {
        TextPaint pCifra = pintura(negrita, 16, azul);
        TextPaint pTexto = pintura(normal, 9, textoSecundario);
        pCifra.setTextAlign(Paint.Align.CENTER);
        pTexto.setTextAlign(Paint.Align.CENTER);
        lienzo.drawText(cifra, x + ancho / 2f, y + 26, pCifra);
        lienzo.drawText(texto, x + ancho / 2f, y + 42, pTexto);
    }

    /** En las páginas siguientes basta con una línea que diga de qué es el informe. */
    private int dibujarCabeceraResto(Canvas lienzo, Datos datos) {
        lienzo.drawText("PillSense · Historial de tomas", MARGEN, MARGEN + 12, pintura(negrita, 11, azul));

        TextPaint pDetalle = pintura(normal, 9, textoSecundario);
        pDetalle.setTextAlign(Paint.Align.RIGHT);
        String detalle = (datos.nombrePaciente != null ? datos.nombrePaciente + " · " : "") + datos.periodo;
        CharSequence recortado = TextUtils.ellipsize(detalle, pDetalle, ANCHO_UTIL / 2f, TextUtils.TruncateAt.END);
        lienzo.drawText(recortado.toString(), ANCHO_PAGINA - MARGEN, MARGEN + 12, pDetalle);

        Paint linea = new Paint();
        linea.setColor(azul);
        linea.setStrokeWidth(1);
        lienzo.drawLine(MARGEN, MARGEN + 22, ANCHO_PAGINA - MARGEN, MARGEN + 22, linea);
        return inicioContenidoResto();
    }

    // ------------------------------------------------------------- gráfica

    /**
     * Un bloque de la gráfica, con el título y la leyenda delante si es el primero y la
     * nota detrás si es el último.
     */
    private void dibujarElementoGrafica(Canvas lienzo, int y, int bloque, int nBloques, int[] rango,
                                        List<GraficaHistorialView.PuntoDia> puntos, int huecos, int maximo) {
        if (bloque == 0) {
            dibujarTituloGrafica(lienzo, y);
            y += ALTO_TITULO_GRAFICA;
        }
        dibujarBloqueGrafica(lienzo, y, puntos, rango[0], rango[1], huecos, maximo);
        y += ALTO_BLOQUE + SEPARACION_BLOQUES;
        if (bloque == nBloques - 1) {
            lienzo.drawText("Las tomas pendientes no se incluyen en la gráfica.",
                    MARGEN, y + 10, pintura(normal, 8.5f, textoSecundario));
        }
    }

    /** "Evolución diaria" y la leyenda Hechas / Olvidadas, como la tarjeta de la T102. */
    private void dibujarTituloGrafica(Canvas lienzo, int y) {
        lienzo.drawText("Evolución diaria", MARGEN, y + 15, pintura(negrita, 12, texto));

        TextPaint pLeyenda = pintura(normal, 9, textoSecundario);
        Paint punto = new Paint(Paint.ANTI_ALIAS_FLAG);
        float base = y + 15;
        float x = ANCHO_PAGINA - MARGEN;

        // De derecha a izquierda: "Olvidadas" con su punto rojo y "Hechas" con el verde
        x -= pLeyenda.measureText("Olvidadas");
        lienzo.drawText("Olvidadas", x, base, pLeyenda);
        punto.setColor(rojo);
        lienzo.drawCircle(x - 8, base - 3.5f, 4, punto);
        x -= 8 + 4 + 14;
        x -= pLeyenda.measureText("Hechas");
        lienzo.drawText("Hechas", x, base, pLeyenda);
        punto.setColor(verde);
        lienzo.drawCircle(x - 8, base - 3.5f, 4, punto);
    }

    /**
     * Barras agrupadas por día: hechas a la izquierda (verde) y olvidadas a la derecha
     * (rojo), como GraficaHistorialView. Aquí se escriben siempre todas las etiquetas y
     * todas las cifras, porque cada bloque tiene como mucho 14 días.
     */
    private void dibujarBloqueGrafica(Canvas lienzo, int y, List<GraficaHistorialView.PuntoDia> puntos,
                                      int inicio, int fin, int huecos, int maximo) {
        Paint fondo = new Paint(Paint.ANTI_ALIAS_FLAG);
        fondo.setColor(niebla);
        lienzo.drawRoundRect(new RectF(MARGEN, y, ANCHO_PAGINA - MARGEN, y + ALTO_BLOQUE), 10, 10, fondo);

        float izquierda = MARGEN + 30;           // sitio para las cifras del eje Y
        float derecha = ANCHO_PAGINA - MARGEN - 10;
        float arriba = y + 22;                   // sitio para la cifra encima de la barra más alta
        float base = y + ALTO_BLOQUE - 30;       // sitio para las dos líneas de la fecha
        float altoUtil = base - arriba;

        // Líneas guía en 0 y en el máximo (el mismo en todos los bloques)
        Paint eje = new Paint(Paint.ANTI_ALIAS_FLAG);
        eje.setColor(gris);
        eje.setAlpha(60);
        eje.setStrokeWidth(0.75f);
        lienzo.drawLine(izquierda, base, derecha, base, eje);
        lienzo.drawLine(izquierda, arriba, derecha, arriba, eje);

        TextPaint pEje = pintura(normal, 8, textoSecundario);
        pEje.setTextAlign(Paint.Align.RIGHT);
        lienzo.drawText("0", izquierda - 5, base + 3, pEje);
        lienzo.drawText(String.valueOf(maximo), izquierda - 5, arriba + 3, pEje);

        float anchoGrupo = (derecha - izquierda) / huecos;
        float anchoBarra = Math.min(12f, anchoGrupo * 0.34f);
        float separacion = 2f;
        float radio = 2.5f;

        Paint pHechas = new Paint(Paint.ANTI_ALIAS_FLAG);
        pHechas.setColor(verde);
        Paint pOlvidadas = new Paint(Paint.ANTI_ALIAS_FLAG);
        pOlvidadas.setColor(rojo);
        TextPaint pValor = pintura(negrita, 7.5f, texto);
        pValor.setTextAlign(Paint.Align.CENTER);
        TextPaint pDiaSemana = pintura(normal, 8, textoSecundario);
        pDiaSemana.setTextAlign(Paint.Align.CENTER);
        TextPaint pFecha = pintura(normal, 8, texto);
        pFecha.setTextAlign(Paint.Align.CENTER);

        RectF barra = new RectF();
        for (int i = inicio; i < fin; i++) {
            GraficaHistorialView.PuntoDia p = puntos.get(i);
            float centro = izquierda + anchoGrupo * (i - inicio + 0.5f);

            if (p.hechas > 0) {
                float alto = p.hechas / (float) maximo * altoUtil;
                float x = centro - separacion / 2f - anchoBarra;
                barra.set(x, base - alto, x + anchoBarra, base);
                lienzo.drawRoundRect(barra, radio, radio, pHechas);
                lienzo.drawText(String.valueOf(p.hechas), x + anchoBarra / 2f, base - alto - 3, pValor);
            }
            if (p.olvidadas > 0) {
                float alto = p.olvidadas / (float) maximo * altoUtil;
                float x = centro + separacion / 2f;
                barra.set(x, base - alto, x + anchoBarra, base);
                lienzo.drawRoundRect(barra, radio, radio, pOlvidadas);
                lienzo.drawText(String.valueOf(p.olvidadas), x + anchoBarra / 2f, base - alto - 3, pValor);
            }

            // Fecha en dos líneas: "lun" y "30/11"
            String etiqueta = p.etiqueta == null ? "" : p.etiqueta;
            int espacio = etiqueta.indexOf(' ');
            if (espacio > 0) {
                lienzo.drawText(etiqueta.substring(0, espacio), centro, base + 11, pDiaSemana);
                lienzo.drawText(etiqueta.substring(espacio + 1), centro, base + 22, pFecha);
            } else {
                lienzo.drawText(etiqueta, centro, base + 16, pFecha);
            }
        }
    }

    // ------------------------------------------------------------- tabla

    private int dibujarCabeceraTabla(Canvas lienzo, int y, TextPaint pCabecera) {
        Paint fondo = new Paint();
        fondo.setColor(azulNoche);
        lienzo.drawRect(MARGEN, y, ANCHO_PAGINA - MARGEN, y + ALTO_CABECERA_TABLA, fondo);

        float base = y + ALTO_CABECERA_TABLA / 2f - (pCabecera.descent() + pCabecera.ascent()) / 2f;
        int x = MARGEN;
        for (int col = 0; col < TITULOS.length; col++) {
            lienzo.drawText(TITULOS[col], x + RELLENO_CELDA, base, pCabecera);
            x += ANCHOS[col];
        }
        return y + ALTO_CABECERA_TABLA;
    }

    private void dibujarFila(Canvas lienzo, int y, int alto, StaticLayout[] celdas, Fila fila, boolean par) {
        if (par) {
            Paint fondo = new Paint();
            fondo.setColor(niebla);
            lienzo.drawRect(MARGEN, y, ANCHO_PAGINA - MARGEN, y + alto, fondo);
        }

        int x = MARGEN;
        for (int col = 0; col < celdas.length; col++) {
            int xTexto = x + RELLENO_CELDA;
            if (col == COL_ESTADO) {
                // El punto va centrado con la primera línea del texto
                float centroY = y + RELLENO_FILA + celdas[col].getLineBaseline(0)
                        - celdas[col].getPaint().getTextSize() * 0.35f;
                dibujarPunto(lienzo, xTexto + TAM_PUNTO / 2f, centroY, fila.tipo);
                xTexto += TAM_PUNTO + 5;
            }
            lienzo.save();
            lienzo.translate(xTexto, y + RELLENO_FILA);
            celdas[col].draw(lienzo);
            lienzo.restore();
            x += ANCHOS[col];
        }

        // Línea fina de separación
        Paint linea = new Paint();
        linea.setColor(gris);
        linea.setAlpha(60);
        linea.setStrokeWidth(0.5f);
        lienzo.drawLine(MARGEN, y + alto, ANCHO_PAGINA - MARGEN, y + alto, linea);
    }

    /**
     * Lleno = tomada/olvidada, hueco = tarde/pendiente, como la leyenda de la pantalla.
     * Verde para hechas y rojo para olvidadas, los mismos colores que la gráfica.
     */
    private void dibujarPunto(Canvas lienzo, float cx, float cy, int tipo) {
        Paint punto = new Paint(Paint.ANTI_ALIAS_FLAG);
        float radio = TAM_PUNTO / 2f;
        switch (tipo) {
            case Fila.TOMADA:
                punto.setColor(verde);
                break;
            case Fila.TARDE:
                punto.setColor(verde);
                punto.setStyle(Paint.Style.STROKE);
                punto.setStrokeWidth(1.5f);
                radio -= 0.75f;
                break;
            case Fila.OLVIDADA:
                punto.setColor(rojo);
                break;
            default:
                punto.setColor(gris);
                punto.setStyle(Paint.Style.STROKE);
                punto.setStrokeWidth(1.5f);
                radio -= 0.75f;
                break;
        }
        lienzo.drawCircle(cx, cy, radio, punto);
    }

    private void dibujarPie(Canvas lienzo, int pagina, int totalPaginas) {
        int y = ALTO_PAGINA - MARGEN;
        Paint linea = new Paint();
        linea.setColor(gris);
        linea.setAlpha(90);
        linea.setStrokeWidth(0.5f);
        lienzo.drawLine(MARGEN, y - 14, ANCHO_PAGINA - MARGEN, y - 14, linea);

        TextPaint pPie = pintura(normal, 8.5f, textoSecundario);
        lienzo.drawText("PillSense · Historial de tomas", MARGEN, y, pPie);
        pPie.setTextAlign(Paint.Align.RIGHT);
        lienzo.drawText("Página " + pagina + " de " + totalPaginas, ANCHO_PAGINA - MARGEN, y, pPie);
    }

    // ------------------------------------------------------------- utilidades

    private TextPaint pintura(Typeface letra, float tam, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(letra);
        p.setTextSize(tam);
        p.setColor(color);
        return p;
    }

    /** Texto partido en líneas para que quepa en el ancho de la columna, sin cortarlo. */
    private static StaticLayout capa(String valor, TextPaint pintura, int ancho) {
        String t = (valor == null || valor.isEmpty()) ? "—" : valor;
        return StaticLayout.Builder.obtain(t, 0, t.length(), pintura, Math.max(1, ancho))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setMaxLines(MAX_LINEAS_CELDA)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }
}
