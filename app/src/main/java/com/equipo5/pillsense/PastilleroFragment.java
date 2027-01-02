package com.equipo5.pillsense;

import android.content.res.ColorStateList;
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
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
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
    // T097: estado de conexión del pastillero (pastilleros/{id}/estado)
    private TextView tvConexion, tvUltimaConexion;
    private DatabaseReference refEstado, refDesfase;
    private ValueEventListener escuchadorEstado, escuchadorDesfase;
    private DataSnapshot ultimoEstado;
    private long desfaseServidor = 0;   // hora del servidor - hora del móvil
    // Se repinta cada 30 s: si la pasarela deja de confirmar el estado, pasa a "Sin datos"
    private final Runnable repintarConexion = new Runnable() {
        @Override
        public void run() {
            pintarConexion();
            View vista = getView();
            if (vista != null) vista.postDelayed(this, 30_000);
        }
    };

    // T105: modo relleno (pastilleros/{id}/modoRelleno). Lo que se ve sale siempre de Firebase,
    // así se mantiene al cambiar de pestaña o volver a abrir la App.
    private View cardModoRelleno;
    private TextView tvRellenoRestante, tvRellenoDetalle, tvUltimoRelleno;
    private Button btnModoRelleno, btnFinalizarRelleno;
    private DatabaseReference refRelleno, refConectado;
    private ValueEventListener escuchadorConectado;
    private DataSnapshot ultimoRelleno;
    private boolean rellenoLegible = true;      // false = sin permiso para leerlo
    private boolean conectadoFirebase = false;  // .info/connected: no se cambia el modo sin conexión
    // Mientras Firebase no confirma el cambio no se enseña como hecho (podría ser solo local)
    private boolean activandoRelleno = false, finalizandoRelleno = false;
    private final ValueEventListener escuchadorRelleno = new ValueEventListener() {
        @Override
        public void onDataChange(@NonNull DataSnapshot datos) {
            ultimoRelleno = datos;
            rellenoLegible = true;
            pintarRelleno();
        }

        @Override
        public void onCancelled(@NonNull DatabaseError error) {
            ultimoRelleno = null;
            rellenoLegible = false;
            pintarRelleno();
        }
    };
    // Cuenta atrás de los 10 minutos (y paso de "pesando" a su resultado)
    private final Runnable repintarRelleno = this::pintarRelleno;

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
        tvConexion = view.findViewById(R.id.tvConexion);             // T097
        tvUltimaConexion = view.findViewById(R.id.tvUltimaConexion);
        pintarConexion();
        // T105: modo relleno
        cardModoRelleno = view.findViewById(R.id.cardModoRelleno);
        tvRellenoRestante = view.findViewById(R.id.tvRellenoRestante);
        tvRellenoDetalle = view.findViewById(R.id.tvRellenoDetalle);
        tvUltimoRelleno = view.findViewById(R.id.tvUltimoRelleno);
        btnModoRelleno = view.findViewById(R.id.btnModoRelleno);
        btnFinalizarRelleno = view.findViewById(R.id.btnFinalizarRelleno);
        btnModoRelleno.setOnClickListener(v -> pedirActivarRelleno());
        btnFinalizarRelleno.setOnClickListener(v -> pedirFinalizarRelleno());
        pintarRelleno();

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
        // T097: hora del servidor, para saber si el estado está al día aunque el reloj del móvil vaya mal
        refDesfase = db.getReference(".info/serverTimeOffset");
        escuchadorDesfase = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                Object valor = datos.getValue();
                desfaseServidor = valor instanceof Number ? ((Number) valor).longValue() : 0;
                pintarConexion();
            }
        };
        refDesfase.addValueEventListener(escuchadorDesfase);
        view.postDelayed(repintarConexion, 30_000);
        // T105: sin conexión con Firebase no se deja cambiar el modo relleno
        refConectado = db.getReference(".info/connected");
        escuchadorConectado = new EscuchadorFirebase() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                conectadoFirebase = Boolean.TRUE.equals(datos.getValue(Boolean.class));
            }
        };
        refConectado.addValueEventListener(escuchadorConectado);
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
        // T097
        if (refDesfase != null && escuchadorDesfase != null) {
            refDesfase.removeEventListener(escuchadorDesfase);
        }
        // T105
        if (refConectado != null && escuchadorConectado != null) {
            refConectado.removeEventListener(escuchadorConectado);
        }
        View vista = getView();
        if (vista != null) {
            vista.removeCallbacks(repintarConexion);
            vista.removeCallbacks(repintarRelleno);
        }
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
                    .addOnFailureListener(e -> aviso("No se ha podido vincular. Inténtalo de nuevo."));
        }).addOnFailureListener(e -> aviso("No se ha podido leer el código. Inténtalo de nuevo."));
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
                // T097: estado de conexión del mismo pastillero, solo el de ESTE paciente
                refEstado = db.getReference("pastilleros").child(id).child("estado").child(uidPaciente);
                refEstado.addValueEventListener(escuchadorEstado);
                // T105: modo relleno del mismo pastillero
                refRelleno = db.getReference("pastilleros").child(id).child("modoRelleno");
                refRelleno.addValueEventListener(escuchadorRelleno);
            }
        };
        escuchadorEstado = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot datos) {
                ultimoEstado = datos;
                pintarConexion();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                // Sin permiso (p. ej. el pastillero se ha vinculado a otro paciente): "Sin datos"
                ultimoEstado = null;
                pintarConexion();
            }
        };
        refIdPastillero.addValueEventListener(escuchadorIdPastillero);
    }

    private void dejarDeEscucharSensores() {
        if (refSensores != null && escuchadorSensores != null) {
            refSensores.removeEventListener(escuchadorSensores);
        }
        refSensores = null;
        // T097: también el estado de conexión del pastillero anterior
        if (refEstado != null && escuchadorEstado != null) {
            refEstado.removeEventListener(escuchadorEstado);
        }
        refEstado = null;
        ultimoEstado = null;
        pintarConexion();
        // T105: también el modo relleno del pastillero anterior
        if (refRelleno != null) refRelleno.removeEventListener(escuchadorRelleno);
        refRelleno = null;
        ultimoRelleno = null;
        rellenoLegible = true;
        pintarRelleno();
    }

    // ---------- T105: modo relleno ----------

    /** Pinta el aviso "Modo relleno activado" o el botón "Modo relleno" según Firebase. */
    private void pintarRelleno() {
        if (btnModoRelleno == null || !isAdded()) return;
        View vista = getView();
        if (vista != null) vista.removeCallbacks(repintarRelleno);

        // Esperando a que Firebase confirme: no se enseña el cambio como hecho
        if (activandoRelleno) {
            cardModoRelleno.setVisibility(View.GONE);
            btnModoRelleno.setVisibility(View.VISIBLE);
            btnModoRelleno.setEnabled(false);
            btnModoRelleno.setText("Activando modo relleno…");
            tvUltimoRelleno.setVisibility(View.GONE);
            return;
        }
        btnModoRelleno.setText("Modo relleno");
        btnFinalizarRelleno.setEnabled(!finalizandoRelleno);
        btnFinalizarRelleno.setText(finalizandoRelleno ? "Finalizando…" : "Finalizar modo relleno");

        DataSnapshot nodo = ultimoRelleno;
        long ahora = System.currentTimeMillis() + desfaseServidor;
        Long inicio = nodo != null ? nodo.child("inicio").getValue(Long.class) : null;
        Long fin = nodo != null ? nodo.child("fin").getValue(Long.class) : null;
        Long cajones = nodo != null ? nodo.child("pesaje").child("cajones").getValue(Long.class) : null;
        EstadoRelleno.Tipo tipo = EstadoRelleno.calcular(
                nodo != null ? nodo.child("activo").getValue(Boolean.class) : null,
                inicio,
                nodo != null ? nodo.child("uid").getValue(String.class) : null,
                PacienteActivo.uidDatos(requireContext()),
                fin,
                nodo != null ? nodo.child("pesaje").child("sesion").getValue(Long.class) : null,
                cajones,
                ahora);

        boolean activo = tipo == EstadoRelleno.Tipo.ACTIVO || finalizandoRelleno;
        cardModoRelleno.setVisibility(activo ? View.VISIBLE : View.GONE);
        btnModoRelleno.setVisibility(activo ? View.GONE : View.VISIBLE);
        btnModoRelleno.setEnabled(refRelleno != null && rellenoLegible);

        if (activo && inicio != null) {
            tvRellenoRestante.setText(EstadoRelleno.textoRestante(EstadoRelleno.restante(inicio, ahora)));
            // La hora del servidor pasada a la del móvil, para que cuadre con su reloj
            String horaFin = new SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(new Date(inicio + EstadoRelleno.DURACION_MS - desfaseServidor));
            tvRellenoDetalle.setText("Abrir los cajones no cuenta como toma y los avisos de los cajones "
                    + "están parados. Se desactiva solo a las " + horaFin + ".");
        }

        String texto;
        if (refRelleno != null && !rellenoLegible) {
            texto = "No se puede consultar el modo relleno de este pastillero.";
        } else {
            long terminado = fin != null ? fin : (inicio != null ? inicio + EstadoRelleno.DURACION_MS : 0);
            texto = EstadoRelleno.textoUltimoRelleno(tipo,
                    new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                            .format(new Date(terminado - desfaseServidor)), cajones);
        }
        tvUltimoRelleno.setVisibility(texto != null && !activo ? View.VISIBLE : View.GONE);
        if (texto != null) tvUltimoRelleno.setText(texto);

        // Cada segundo mientras está activo o pesando (cuenta atrás y fin a los 10 minutos)
        if (vista != null && (tipo == EstadoRelleno.Tipo.ACTIVO || tipo == EstadoRelleno.Tipo.PESANDO)) {
            vista.postDelayed(repintarRelleno, 1000);
        }
    }

    private void pedirActivarRelleno() {
        new AlertDialog.Builder(requireContext())
                .setTitle("Modo relleno")
                .setMessage("Actívalo antes de rellenar los cajones. Mientras esté activo, abrir un cajón "
                        + "no contará como toma y el pastillero no dará avisos de los cajones. "
                        + "Se desactiva solo a los 10 minutos.")
                .setPositiveButton("Activar", (dialogo, cual) -> activarRelleno())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Guarda modoRelleno = {activo: true, inicio: hora del servidor, uid, por}. */
    private void activarRelleno() {
        FirebaseUser yo = FirebaseAuth.getInstance().getCurrentUser();
        String uidPaciente = PacienteActivo.uidDatos(requireContext());
        DatabaseReference ref = refRelleno;
        if (yo == null || uidPaciente == null || ref == null) {
            aviso("Primero vincula un pastillero.");
            return;
        }
        if (!conectadoFirebase) {
            aviso("Sin conexión con el servidor. El modo relleno no se ha activado.");
            return;
        }
        Map<String, Object> datos = new HashMap<>();
        datos.put("activo", true);
        datos.put("inicio", ServerValue.TIMESTAMP);   // hora del servidor: la usa la pasarela para los 10 min
        datos.put("uid", uidPaciente);
        datos.put("por", yo.getUid());

        activandoRelleno = true;
        pintarRelleno();
        ref.setValue(datos).addOnCompleteListener(tarea -> {
            activandoRelleno = false;
            if (tarea.isSuccessful()) {
                aviso("Modo relleno activado");
            } else {
                aviso(errorRelleno("activar", tarea.getException()));
            }
            pintarRelleno();
        });
    }

    private void pedirFinalizarRelleno() {
        new AlertDialog.Builder(requireContext())
                .setTitle("Finalizar modo relleno")
                .setMessage("El pastillero pesará los cajones y guardará el peso como stock nuevo. "
                        + "Después, abrir un cajón volverá a contar como toma.")
                .setPositiveButton("Finalizar", (dialogo, cual) -> finalizarRelleno())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Termina el relleno que se está viendo (las reglas solo dejan terminar ese mismo). */
    private void finalizarRelleno() {
        FirebaseUser yo = FirebaseAuth.getInstance().getCurrentUser();
        DatabaseReference ref = refRelleno;
        DataSnapshot nodo = ultimoRelleno;
        if (yo == null || ref == null || nodo == null || !nodo.hasChild("inicio")) return;
        if (!conectadoFirebase) {
            aviso("Sin conexión con el servidor. El modo relleno sigue activo.");
            return;
        }
        Map<String, Object> datos = new HashMap<>();
        datos.put("activo", false);
        datos.put("inicio", nodo.child("inicio").getValue(Long.class));
        datos.put("uid", nodo.child("uid").getValue(String.class));
        datos.put("por", nodo.child("por").getValue(String.class));
        datos.put("fin", ServerValue.TIMESTAMP);
        datos.put("motivoFin", "manual");
        datos.put("finPor", yo.getUid());

        finalizandoRelleno = true;
        pintarRelleno();
        ref.setValue(datos).addOnCompleteListener(tarea -> {
            finalizandoRelleno = false;
            if (tarea.isSuccessful()) {
                aviso("Modo relleno finalizado. El pastillero está pesando los cajones.");
            } else {
                aviso(errorRelleno("finalizar", tarea.getException()));
            }
            pintarRelleno();
        });
    }

    private static String errorRelleno(String accion, @Nullable Exception e) {
        String mensaje = e != null && e.getMessage() != null ? e.getMessage() : "";
        if (mensaje.toLowerCase(Locale.ROOT).contains("permission")) {
            return "No se ha podido " + accion + " el modo relleno: no tienes permiso en este pastillero "
                    + "o el modo ya había cambiado.";
        }
        return "No se ha podido " + accion + " el modo relleno. Inténtalo de nuevo.";
    }

    /** T097: pinta "Conectado / Desconectado / En reposo / Sin datos" y la última conexión. */
    private void pintarConexion() {
        if (tvConexion == null || !isAdded()) return;
        DataSnapshot estado = ultimoEstado;
        Long momento = estado != null ? estado.child("momento").getValue(Long.class) : null;
        EstadoConexion.Tipo tipo = EstadoConexion.calcular(
                estado != null ? estado.child("estado").getValue(String.class) : null,
                estado != null ? estado.child("uid").getValue(String.class) : null,
                PacienteActivo.uidDatos(requireContext()),
                estado != null ? estado.child("revisado").getValue(Long.class) : null,
                System.currentTimeMillis() + desfaseServidor);

        int fondo = R.color.gris_pizarra, letra = R.color.white;
        if (tipo == EstadoConexion.Tipo.CONECTADO) {
            fondo = R.color.verde_menta;
            letra = R.color.azul_noche;
        } else if (tipo == EstadoConexion.Tipo.DESCONECTADO) {
            fondo = R.color.error_suave;
        }
        tvConexion.setText(EstadoConexion.texto(tipo));
        tvConexion.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(), fondo)));
        tvConexion.setTextColor(ContextCompat.getColor(requireContext(), letra));

        if (tipo == EstadoConexion.Tipo.CONECTADO) {
            tvUltimaConexion.setText("Ahora");
        } else if (tipo == EstadoConexion.Tipo.SIN_DATOS) {
            tvUltimaConexion.setText("Sin datos");
        } else if (momento == null) {
            tvUltimaConexion.setText("Desconocida");   // la pasarela no sabe cuándo se cortó
        } else {
            tvUltimaConexion.setText(new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                    .format(new Date(momento)));
        }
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
                Toast.makeText(requireContext(), R.string.error_cargar_datos, Toast.LENGTH_LONG).show();
            }
        }
    }
}