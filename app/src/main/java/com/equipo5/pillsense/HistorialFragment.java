package com.equipo5.pillsense;

import android.app.DatePickerDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pestaña "Historial" (T042 + T102).
 *
 * Muestra la gráfica de evolución diaria (tomas hechas vs. olvidadas), los filtros
 * por rango de fechas y estado, y la tabla detallada por horas.
 */
public class HistorialFragment extends Fragment {

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    private static final String ESTADO_TOMADA = "tomada";

    // Filtro de estado
    private static final int TODAS = 0, TOMADAS = 1, OLVIDADAS = 2;

    // Estado de cada celda. De menor a mayor importancia: si a una hora hay varias
    // tomas, en la celda manda la peor (una olvidada tapa a una tomada).
    private static final int VACIA = 0, TOMADA = 1, TARDE = 2, PENDIENTE = 3, OLVIDADA = 4;

    // Si el rango es muy largo la tabla no cabe a lo ancho, así que se limitan las columnas
    private static final int MAXIMO_COLUMNAS = 6;

    private final SimpleDateFormat formatoClave = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
    private final SimpleDateFormat formatoDiaSemana = new SimpleDateFormat("EEE", new Locale("es", "ES"));
    private final SimpleDateFormat formatoDiaMes = new SimpleDateFormat("d MMM", new Locale("es", "ES"));
    private final SimpleDateFormat formatoDiaGrafica = new SimpleDateFormat("d/M", new Locale("es", "ES"));
    private final SimpleDateFormat formatoTituloDetalle =
            new SimpleDateFormat("EEEE d 'de' MMMM", new Locale("es", "ES"));

    private final Calendar desde = Calendar.getInstance();
    private final Calendar hasta = Calendar.getInstance();
    private int filtroEstado = TODAS;
    private String filtroMedicamento = null;   // T122: null = todos

    private final List<Toma> tomasProgramadas = new ArrayList<>();
    private DataSnapshot registros;

    // T103: cada consulta lleva un número. Solo vale la última; las respuestas que llegan
    // tarde de consultas anteriores se ignoran. Se guarda para qué paciente y fechas se
    // completó, y así el PDF solo se hace con datos que cuadran con lo que se ve.
    private int consultaActual = 0, consultaCompletada = -1;
    private String uidCargado, desdeCargado, hastaCargado;
    private final ExportadorHistorialPdf exportador = new ExportadorHistorialPdf(this);

    private LinearLayout cabeceraHoras, tabla;
    private TextView tvSinResultados, tvPeriodo, tvPorcentaje, tvTomasSemana, tvOlvidadas;
    private MaterialButton btnDesde, btnHasta, btnTodas, btnTomadas, btnOlvidadas, btnMedicamento;
    private GraficaHistorialView graficaHistorial;
    private View cardGraficaHistorial;

    public HistorialFragment() {
        super(R.layout.fragment_historial);
    }

    @Override
    public void onViewCreated(@NonNull View vista, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(vista, savedInstanceState);

        cabeceraHoras = vista.findViewById(R.id.cabeceraHoras);
        tabla = vista.findViewById(R.id.tablaSemana);
        tvSinResultados = vista.findViewById(R.id.tvSinResultados);
        tvPeriodo = vista.findViewById(R.id.tvPeriodo);
        tvPorcentaje = vista.findViewById(R.id.tvPorcentaje);
        tvTomasSemana = vista.findViewById(R.id.tvTomasSemana);
        tvOlvidadas = vista.findViewById(R.id.tvOlvidadas);
        btnDesde = vista.findViewById(R.id.btnDesde);
        btnHasta = vista.findViewById(R.id.btnHasta);
        btnMedicamento = vista.findViewById(R.id.btnMedicamento);
        btnTodas = vista.findViewById(R.id.btnTodas);
        btnTomadas = vista.findViewById(R.id.btnTomadas);
        btnOlvidadas = vista.findViewById(R.id.btnOlvidadas);
        graficaHistorial = vista.findViewById(R.id.graficaHistorial);
        cardGraficaHistorial = vista.findViewById(R.id.cardGraficaHistorial);

        // Por defecto, la última semana contando hoy (como en el prototipo)
        long ahora = System.currentTimeMillis();
        hasta.setTimeInMillis(ahora);
        desde.setTimeInMillis(ahora);
        desde.add(Calendar.DAY_OF_MONTH, -6);
        aMedianoche(desde);
        aMedianoche(hasta);

        btnDesde.setOnClickListener(v -> elegirFecha(desde, true));
        btnHasta.setOnClickListener(v -> elegirFecha(hasta, false));
        btnMedicamento.setOnClickListener(v -> elegirMedicamento());
        btnTodas.setOnClickListener(v -> cambiarFiltro(TODAS));
        btnTomadas.setOnClickListener(v -> cambiarFiltro(TOMADAS));
        btnOlvidadas.setOnClickListener(v -> cambiarFiltro(OLVIDADAS));
        vista.findViewById(R.id.btnExportarPdf).setOnClickListener(v -> exportarPdf());

        pintarBotones();
        cargar();
    }

    @Override
    public void onResume() {
        super.onResume();
        // Al volver a la pestaña puede haber tomas o registros nuevos
        cargar();
    }

    // ------------------------------------------------------------- filtros

    private void elegirFecha(Calendar cual, boolean esDesde) {
        new DatePickerDialog(requireContext(), (picker, anio, mes, dia) -> {
            cual.set(anio, mes, dia);
            aMedianoche(cual);
            // Que el rango no quede del revés
            if (esDesde && desde.after(hasta)) hasta.setTime(desde.getTime());
            if (!esDesde && hasta.before(desde)) desde.setTime(hasta.getTime());
            pintarBotones();
            cargar();
        }, cual.get(Calendar.YEAR), cual.get(Calendar.MONTH), cual.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void cambiarFiltro(int nuevo) {
        filtroEstado = nuevo;
        pintarBotones();
        mostrar();   // cambiar de estado no necesita volver a consultar
    }
    /** T122: lista con los medicamentos de las tomas cargadas, para ver solo uno. */
    private void elegirMedicamento() {
        if (registros == null || consultaCompletada != consultaActual) {
            exportador.avisar("El historial aún se está cargando. Inténtalo en unos segundos");
            return;
        }

        // Sin repetir y en orden alfabético, sin distinguir mayúsculas
        TreeSet<String> nombres = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Toma toma : tomasProgramadas) {
            String nombre = toma.getNombreMedicamento();
            if (nombre != null && !nombre.trim().isEmpty()) nombres.add(nombre.trim());
        }
        // El elegido sigue en la lista aunque no tenga tomas en estas fechas
        if (filtroMedicamento != null) nombres.add(filtroMedicamento);

        List<String> opciones = new ArrayList<>();
        opciones.add("Todos");
        opciones.addAll(nombres);

        int marcada = 0;
        for (int i = 1; i < opciones.size(); i++) {
            if (opciones.get(i).equalsIgnoreCase(filtroMedicamento)) marcada = i;
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Elige un medicamento")
                .setSingleChoiceItems(opciones.toArray(new String[0]), marcada, (dialogo, posicion) -> {
                    filtroMedicamento = posicion == 0 ? null : opciones.get(posicion);
                    pintarBotones();
                    mostrar();
                    dialogo.dismiss();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    /** T122: las tomas del medicamento elegido, o todas si no se ha elegido ninguno. */
    private List<Toma> tomasFiltradas() {
        if (filtroMedicamento == null) return tomasProgramadas;
        List<Toma> filtradas = new ArrayList<>();
        for (Toma toma : tomasProgramadas) {
            String nombre = toma.getNombreMedicamento();
            if (nombre != null && nombre.trim().equalsIgnoreCase(filtroMedicamento)) {
                filtradas.add(toma);
            }
        }
        return filtradas;
    }
    private void pintarBotones() {
        btnDesde.setText("Desde: " + formatoDiaMes.format(desde.getTime()));
        btnHasta.setText("Hasta: " + formatoDiaMes.format(hasta.getTime()));
        btnMedicamento.setText("Medicamento: "
                + (filtroMedicamento == null ? "Todos" : filtroMedicamento));
        resaltar(btnTodas, filtroEstado == TODAS);
        resaltar(btnTomadas, filtroEstado == TOMADAS);
        resaltar(btnOlvidadas, filtroEstado == OLVIDADAS);
    }

    /** El botón elegido va en verde; los otros, apagados. */
    private void resaltar(MaterialButton boton, boolean elegido) {
        boton.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(),
                elegido ? R.color.verde_menta : R.color.fondo_tarjeta)));
        boton.setTextColor(ContextCompat.getColor(requireContext(),
                elegido ? R.color.azul_noche : R.color.texto_secundario));
    }

    // ------------------------------------------------------------- datos

    /** Pide los horarios y, con ellos, los registros del rango elegido. */
    private void cargar() {
        String uidDatos = PacienteActivo.uidDatos(requireContext());
        if (uidDatos == null) return;
        final int consulta = ++consultaActual;
        final String claveDesde = formatoClave.format(desde.getTime());
        final String claveHasta = formatoClave.format(hasta.getTime());

        FirebaseDatabase bd = FirebaseDatabase.getInstance(DB_URL);
        DatabaseReference refTomas = bd.getReference("tomas").child(uidDatos);
        DatabaseReference refRegistros = bd.getReference("registros").child(uidDatos);

        refTomas.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                if (!isAdded() || consulta != consultaActual) return;
                tomasProgramadas.clear();
                Set<String> idsActivos = new HashSet<>();

                for (DataSnapshot hijo : datos.getChildren()) {
                    Toma toma = hijo.getValue(Toma.class);
                    if (toma != null) {
                        if (toma.getId() == null) toma.setId(hijo.getKey());
                        tomasProgramadas.add(toma);
                        idsActivos.add(toma.getId());
                    }
                }

                // Aquí está el filtro por fechas: la clave de cada hijo es la fecha
                refRegistros.orderByKey()
                        .startAt(claveDesde)
                        .endAt(claveHasta)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(@NonNull DataSnapshot datosRegistros) {
                                if (!isAdded() || consulta != consultaActual) return;
                                registros = datosRegistros;

                                // Reconstruir tomas caducadas/borradas que tengan registro en este rango
                                Set<String> idsReconstruidos = new HashSet<>();
                                for (DataSnapshot diaSnap : datosRegistros.getChildren()) {
                                    for (DataSnapshot regSnap : diaSnap.getChildren()) {
                                        String idToma = regSnap.getKey();
                                        if (idToma == null || idsActivos.contains(idToma) || idsReconstruidos.contains(idToma)) {
                                            continue;
                                        }
                                        String horaReg = regSnap.child("hora").getValue(String.class);
                                        if (horaReg == null) continue;

                                        String nombre = regSnap.child("nombreMedicamento").getValue(String.class);
                                        String horaLim = regSnap.child("horaLimite").getValue(String.class);
                                        Integer cajon = regSnap.child("cajon").getValue(Integer.class);

                                        Toma historica = new Toma(
                                                idToma,
                                                null,
                                                nombre != null ? nombre : "Medicamento",
                                                cajon != null ? cajon : 0,
                                                horaReg,
                                                horaLim != null ? horaLim : horaReg
                                        );
                                        tomasProgramadas.add(historica);
                                        idsReconstruidos.add(idToma);
                                    }
                                }

                                consultaCompletada = consulta;
                                uidCargado = uidDatos;
                                desdeCargado = claveDesde;
                                hastaCargado = claveHasta;
                                mostrar();
                            }

                            @Override
                            public void onCancelled(@NonNull DatabaseError error) { }
                        });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        });
    }

    // ------------------------------------------------------------- pintar

    private void mostrar() {
        if (!isAdded() || registros == null) return;

        // Las columnas son las horas distintas de los medicamentos del usuario
        TreeSet<String> horasOrdenadas = new TreeSet<>();
        for (Toma toma : tomasFiltradas()) {
            if (toma.getHora() != null) horasOrdenadas.add(toma.getHora());
        }
        List<String> horas = new ArrayList<>(horasOrdenadas);
        if (horas.size() > MAXIMO_COLUMNAS) horas = horas.subList(0, MAXIMO_COLUMNAS);

        float densidad = getResources().getDisplayMetrics().density;
        int anchoDia = Math.round(56 * densidad);

        // Cabecera con las horas
        cabeceraHoras.removeAllViews();
        cabeceraHoras.addView(new View(requireContext()),
                new LinearLayout.LayoutParams(anchoDia, 1));
        for (String hora : horas) {
            TextView tvHora = new TextView(requireContext());
            tvHora.setText(hora);
            tvHora.setTextSize(13);
            tvHora.setGravity(Gravity.CENTER);
            tvHora.setTextColor(ContextCompat.getColor(requireContext(), R.color.texto_secundario));
            cabeceraHoras.addView(tvHora, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }

        // Una fila por día del rango + puntos de la gráfica
        tabla.removeAllViews();
        List<GraficaHistorialView.PuntoDia> puntosGrafica = new ArrayList<>();
        Calendar dia = (Calendar) desde.clone();
        String claveHoy = formatoClave.format(new Date());
        String claveHasta = formatoClave.format(hasta.getTime());
        boolean rangoCorto = diasDelRango() <= 7;

        int tomadas = 0, olvidadas = 0, total = 0, celdasPintadas = 0;

        while (formatoClave.format(dia.getTime()).compareTo(claveHasta) <= 0) {
            String clave = formatoClave.format(dia.getTime());
            boolean esHoy = clave.equals(claveHoy);

            int hechasDia = 0;
            int olvidadasDia = 0;

            for (Toma toma : tomasFiltradas()) {
                int estado = estadoDeToma(toma, clave, esHoy);
                if (estado == TOMADA || estado == TARDE) {
                    tomadas++;
                    total++;
                    hechasDia++;
                } else if (estado == OLVIDADA) {
                    olvidadas++;
                    total++;
                    olvidadasDia++;
                }
            }

            // Añadimos el punto del día a la gráfica respetando el filtro de fechas (y estado)
            String etiquetaDia = rangoCorto
                    ? formatoDiaSemana.format(dia.getTime())
                    : formatoDiaGrafica.format(dia.getTime());
            puntosGrafica.add(puntoDeGrafica(etiquetaDia, hechasDia, olvidadasDia));

            LinearLayout fila = new LinearLayout(requireContext());
            fila.setOrientation(LinearLayout.HORIZONTAL);
            fila.setGravity(Gravity.CENTER_VERTICAL);
            fila.setPadding(0, Math.round(8 * densidad), 0, Math.round(8 * densidad));

            TextView tvDia = new TextView(requireContext());
            tvDia.setText(rangoCorto
                    ? formatoDiaSemana.format(dia.getTime())
                    : formatoDiaMes.format(dia.getTime()));
            tvDia.setTextSize(15);
            tvDia.setTextColor(ContextCompat.getColor(requireContext(),
                    esHoy ? R.color.texto_principal : R.color.texto_secundario));
            if (esHoy) tvDia.setTypeface(tvDia.getTypeface(), Typeface.BOLD);
            fila.addView(tvDia, new LinearLayout.LayoutParams(anchoDia,
                    LinearLayout.LayoutParams.WRAP_CONTENT));

            for (String hora : horas) {
                int estado = estadoDe(clave, hora, esHoy);

                FrameLayout celda = new FrameLayout(requireContext());
                if (seVeConElFiltro(estado)) {
                    ImageView icono = new ImageView(requireContext());
                    ponerIcono(icono, estado);
                    int tam = Math.round(28 * densidad);
                    celda.addView(icono, new FrameLayout.LayoutParams(tam, tam, Gravity.CENTER));
                    if (estado != VACIA) celdasPintadas++;
                }

                if (estado != VACIA) {
                    final Date fechaCelda = dia.getTime();
                    final String claveCelda = clave;
                    final String horaCelda = hora;
                    final boolean hoyCelda = esHoy;
                    celda.setOnClickListener(v ->
                            mostrarDetalle(fechaCelda, claveCelda, horaCelda, hoyCelda));
                }
                fila.addView(celda, new LinearLayout.LayoutParams(0,
                        Math.round(40 * densidad), 1));
            }

            tabla.addView(fila);
            dia.add(Calendar.DAY_OF_MONTH, 1);
        }

        // Actualiza la gráfica diaria
        if (graficaHistorial != null && cardGraficaHistorial != null) {
            cardGraficaHistorial.setVisibility(puntosGrafica.isEmpty() ? View.GONE : View.VISIBLE);
            graficaHistorial.setDatos(puntosGrafica);
        }

        // Resumen: se calcula con todo el rango, no con lo que deja ver el filtro
        int porcentaje = total == 0 ? 0 : Math.round(tomadas * 100f / total);
        tvPeriodo.setText(textoPeriodo());
        tvPorcentaje.setText(porcentaje + "%");
        tvTomasSemana.setText(tomadas + " de " + total + " tomas");
        tvOlvidadas.setText(olvidadas + (olvidadas == 1 ? " olvidada" : " olvidadas"));

        boolean vacio = horas.isEmpty() || celdasPintadas == 0;
        tvSinResultados.setVisibility(vacio ? View.VISIBLE : View.GONE);
    }

    /**
     * Diálogo con el detalle de una casilla: las pastillas que tocaban ese día a esa hora,
     * cómo acabó cada una y a qué hora se tomó.
     */
    private void mostrarDetalle(Date fecha, String clave, String hora, boolean esHoy) {
        StringBuilder texto = new StringBuilder();
        for (Toma toma : tomasFiltradas()) {
            if (!hora.equals(toma.getHora())) continue;

            int estado = estadoDeToma(toma, clave, esHoy);
            if (estado == VACIA) continue;

            if (texto.length() > 0) texto.append("\n\n");
            texto.append(toma.getNombreMedicamento() == null
                    ? "Sin nombre" : toma.getNombreMedicamento());
            texto.append("\n").append(nombreDelEstado(estado));

            String horaReal = registros.child(clave)
                    .child(toma.getId() == null ? "" : toma.getId())
                    .child("horaReal").getValue(String.class);
            if (horaReal != null) texto.append(" a las ").append(horaReal);
            if (toma.getCajon() > 0) texto.append(" · cajón ").append(toma.getCajon());
        }
        if (texto.length() == 0) return;

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(formatoTituloDetalle.format(fecha) + " · " + hora)
                .setMessage(texto.toString())
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private String nombreDelEstado(int estado) {
        switch (estado) {
            case TOMADA:    return "Tomada";
            case TARDE:     return "Tomada tarde";
            case PENDIENTE: return "Pendiente";
            case OLVIDADA:  return "Olvidada";
            default:        return "";
        }
    }

    // ------------------------------------------------------------- exportar a PDF (T103)

    /**
     * Hace una foto fija de lo que se está viendo (paciente, fechas, filtro y tomas) y se
     * la pasa al exportador. Solo si los datos cargados son los del paciente y las fechas
     * que hay ahora mismo en pantalla.
     */
    private void exportarPdf() {
        String uidAhora = PacienteActivo.uidDatos(requireContext());
        String claveDesde = formatoClave.format(desde.getTime());
        String claveHasta = formatoClave.format(hasta.getTime());

        if (claveDesde.compareTo(claveHasta) > 0) {
            exportador.avisar("El rango de fechas no es válido");
            return;
        }
        boolean datosAlDia = registros != null
                && consultaCompletada == consultaActual
                && uidAhora != null && uidAhora.equals(uidCargado)
                && claveDesde.equals(desdeCargado) && claveHasta.equals(hastaCargado);
        if (!datosAlDia) {
            exportador.avisar("Los datos de estas fechas aún no se han cargado. Inténtalo en unos segundos");
            return;
        }

        // Resumen, gráfica y tabla salen del mismo recorrido y de los mismos datos
        int tomadas = 0, olvidadas = 0, total = 0;
        List<GraficaHistorialView.PuntoDia> puntos = new ArrayList<>();
        List<GeneradorPdfHistorial.Fila> filas = new ArrayList<>();

        List<Toma> ordenadas = new ArrayList<>(tomasFiltradas());
        ordenadas.sort((a, b) -> {
            String ha = a.getHora() == null ? "" : a.getHora();
            String hb = b.getHora() == null ? "" : b.getHora();
            if (!ha.equals(hb)) return ha.compareTo(hb);
            String na = a.getNombreMedicamento() == null ? "" : a.getNombreMedicamento();
            String nb = b.getNombreMedicamento() == null ? "" : b.getNombreMedicamento();
            return na.compareToIgnoreCase(nb);
        });

        Locale es = new Locale("es", "ES");
        SimpleDateFormat fechaFila = new SimpleDateFormat("EEE dd/MM/yyyy", es);
        // Etiqueta del día en la gráfica del PDF: "lun 30/11" (se pinta en dos líneas)
        SimpleDateFormat fechaGrafica = new SimpleDateFormat("EEE d/M", es);
        Calendar dia = (Calendar) desde.clone();
        String claveHoy = formatoClave.format(new Date());

        while (formatoClave.format(dia.getTime()).compareTo(claveHasta) <= 0) {
            String clave = formatoClave.format(dia.getTime());
            int hechasDia = 0, olvidadasDia = 0;

            for (Toma toma : ordenadas) {
                int estado = estadoDeToma(toma, clave, clave.equals(claveHoy));

                // Mismo recuento que mostrar(): el resumen es de todo el rango, sin filtro
                if (estado == TOMADA || estado == TARDE) { tomadas++; total++; hechasDia++; }
                else if (estado == OLVIDADA) { olvidadas++; total++; olvidadasDia++; }

                if (!seVeConElFiltro(estado)) continue;   // también descarta VACIA

                String horaReal = registros.child(clave)
                        .child(toma.getId() == null ? "" : toma.getId())
                        .child("horaReal").getValue(String.class);
                int tipo = estado == TOMADA ? GeneradorPdfHistorial.Fila.TOMADA
                        : estado == TARDE ? GeneradorPdfHistorial.Fila.TARDE
                        : estado == OLVIDADA ? GeneradorPdfHistorial.Fila.OLVIDADA
                        : GeneradorPdfHistorial.Fila.PENDIENTE;

                filas.add(new GeneradorPdfHistorial.Fila(
                        fechaFila.format(dia.getTime()),
                        toma.getHora(),
                        toma.getNombreMedicamento() == null ? "Sin nombre" : toma.getNombreMedicamento(),
                        toma.getCajon() > 0 ? String.valueOf(toma.getCajon()) : null,
                        nombreDelEstado(estado),
                        horaReal,
                        tipo));
            }

            // El punto del día con la misma regla que la gráfica de la pantalla (T102)
            puntos.add(puntoDeGrafica(fechaGrafica.format(dia.getTime()), hechasDia, olvidadasDia));
            dia.add(Calendar.DAY_OF_MONTH, 1);
        }

        if (filas.isEmpty()) {
            exportador.avisar("No hay tomas en estas fechas para exportar");
            return;
        }

        SimpleDateFormat fechaLarga = new SimpleDateFormat("d 'de' MMMM 'de' yyyy", es);
        String periodo = "Del " + fechaLarga.format(desde.getTime())
                + " al " + fechaLarga.format(hasta.getTime());
        String filtro = filtroEstado == TOMADAS ? "Tomadas"
                : filtroEstado == OLVIDADAS ? "Olvidadas" : "Todas";
        if (filtroMedicamento != null) filtro += " · Medicamento: " + filtroMedicamento;
        String generado = new SimpleDateFormat("dd/MM/yyyy HH:mm", es).format(new Date());

        exportador.exportar(new GeneradorPdfHistorial.Datos(uidCargado,
                ExportadorHistorialPdf.nombrePaciente(requireContext()),
                claveDesde, claveHasta, periodo, filtro, generado,
                tomadas, olvidadas, total, puntos, filas));
    }

    /**
     * Punto de la gráfica de un día (T102) con el filtro de estado aplicado: con "Tomadas"
     * no se cuentan las olvidadas y con "Olvidadas" no se cuentan las hechas.
     * Lo usan la gráfica de la pantalla y la del PDF (T103), para que digan lo mismo.
     */
    private GraficaHistorialView.PuntoDia puntoDeGrafica(String etiqueta, int hechasDia, int olvidadasDia) {
        int hechas = (filtroEstado == OLVIDADAS) ? 0 : hechasDia;
        int olvidadas = (filtroEstado == TOMADAS) ? 0 : olvidadasDia;
        return new GraficaHistorialView.PuntoDia(etiqueta, hechas, olvidadas);
    }

    /** Estado de la celda de un día y una hora. Si hay varias tomas a esa hora, manda la peor. */
    private int estadoDe(String clave, String hora, boolean esHoy) {
        int peor = VACIA;
        for (Toma toma : tomasFiltradas()) {
            if (!hora.equals(toma.getHora())) continue;
            int estado = estadoDeToma(toma, clave, esHoy);
            if (estado > peor) peor = estado;
        }
        return peor;
    }

    /**
     * Estado de una toma concreta en un día concreto.
     * Devuelve VACIA si ese día la toma todavía no existía.
     */
    private int estadoDeToma(Toma toma, String clave, boolean esHoy) {
        if (clave.compareTo(formatoClave.format(new Date())) > 0) return VACIA;

        DataSnapshot registro = registros.child(clave)
                .child(toma.getId() == null ? "" : toma.getId());

        // Si es una toma ya borrada/caducada (reconstruida desde registros), solo se muestra los días con registro
        if (toma.getIdMedicamento() == null && !registro.exists()) {
            return VACIA;
        }

        boolean tomada = registro.exists()
                && ESTADO_TOMADA.equals(registro.child("estado").getValue(String.class));

        if (!registro.exists()) {
            String creada = fechaDeCreacion(toma.getId());
            if (creada != null && clave.compareTo(creada) < 0) return VACIA;
        }

        if (tomada) {
            String horaReal = registro.child("horaReal").getValue(String.class);
            return seTomoTarde(toma, horaReal) ? TARDE : TOMADA;
        }
        if (esHoy && !pasoLaHoraLimite(toma)) return PENDIENTE;
        return OLVIDADA;
    }

    /**
     * El día en que se creó la toma, sacado de su identificador.
     */
    private String fechaDeCreacion(String id) {
        if (id == null || id.length() < 8 || !id.startsWith("-")) return null;
        final String ALFABETO =
                "-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz";
        long milis = 0;
        for (int i = 0; i < 8; i++) {
            int valor = ALFABETO.indexOf(id.charAt(i));
            if (valor < 0) return null;
            milis = milis * 64 + valor;
        }
        if (milis < 1_000_000_000_000L || milis > System.currentTimeMillis() + 86_400_000L) {
            return null;
        }
        return formatoClave.format(new Date(milis));
    }

    private boolean seTomoTarde(Toma toma, String horaReal) {
        String limite = toma.getHoraLimite();
        return horaReal != null && limite != null && horaReal.compareTo(limite) > 0;
    }

    private boolean pasoLaHoraLimite(Toma toma) {
        String limite = toma.getHoraLimite() != null ? toma.getHoraLimite() : toma.getHora();
        if (limite == null) return false;
        String ahora = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        return ahora.compareTo(limite) >= 0;
    }

    private boolean seVeConElFiltro(int estado) {
        if (estado == VACIA) return false;
        if (filtroEstado == TOMADAS) return estado == TOMADA || estado == TARDE;
        if (filtroEstado == OLVIDADAS) return estado == OLVIDADA;
        return true;
    }

    /** Mismos iconos y colores que la leyenda del prototipo. */
    private void ponerIcono(ImageView icono, int estado) {
        int verde = ContextCompat.getColor(requireContext(), R.color.verde_menta);
        switch (estado) {
            case TOMADA:
                icono.setImageResource(R.drawable.ic_toma_hecha);
                icono.setColorFilter(verde);
                break;
            case TARDE:
                icono.setImageResource(R.drawable.ic_toma_pendiente);
                icono.setColorFilter(verde);
                break;
            case OLVIDADA:
                icono.setImageResource(R.drawable.ic_toma_olvidada);
                icono.setColorFilter(ContextCompat.getColor(requireContext(), R.color.toma_olvidada));
                break;
            default:
                icono.setImageResource(R.drawable.ic_toma_pendiente);
                icono.setColorFilter(ContextCompat.getColor(requireContext(), R.color.pestana_inactiva));
                break;
        }
    }

    private static void aMedianoche(Calendar cuando) {
        cuando.set(Calendar.HOUR_OF_DAY, 0);
        cuando.set(Calendar.MINUTE, 0);
        cuando.set(Calendar.SECOND, 0);
        cuando.set(Calendar.MILLISECOND, 0);
    }

    private int diasDelRango() {
        long milis = hasta.getTimeInMillis() - desde.getTimeInMillis();
        return (int) Math.round(milis / (24d * 60 * 60 * 1000)) + 1;
    }

    /** "Esta semana · 1 al 7 de noviembre" cuando el rango son los últimos 7 días. */
    private String textoPeriodo() {
        SimpleDateFormat soloDia = new SimpleDateFormat("d", new Locale("es", "ES"));
        SimpleDateFormat diaYMes = new SimpleDateFormat("d 'de' MMMM", new Locale("es", "ES"));
        boolean mismoMes = desde.get(Calendar.MONTH) == hasta.get(Calendar.MONTH)
                && desde.get(Calendar.YEAR) == hasta.get(Calendar.YEAR);
        String rango = (mismoMes ? soloDia.format(desde.getTime()) : diaYMes.format(desde.getTime()))
                + " al " + diaYMes.format(hasta.getTime());

        Calendar haceUnaSemana = Calendar.getInstance();
        haceUnaSemana.add(Calendar.DAY_OF_MONTH, -6);
        boolean esLaSemana = formatoClave.format(desde.getTime())
                .equals(formatoClave.format(haceUnaSemana.getTime()))
                && formatoClave.format(hasta.getTime()).equals(formatoClave.format(new Date()));

        return (esLaSemana ? "Esta semana · " : "Del ") + rango;
    }
}