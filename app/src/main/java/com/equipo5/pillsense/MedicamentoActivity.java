package com.equipo5.pillsense;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import android.graphics.Bitmap;
import android.widget.ImageView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import android.view.View;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;

/** Pantalla para añadir un medicamento. Se guarda en medicamentos/{uid}/{id} de Realtime Database. */
public class MedicamentoActivity extends AppCompatActivity {

    public static final String EXTRA_ID = "idMedicamento";

    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    // Medicamentos del usuario que ha iniciado sesión
    private DatabaseReference refMedicamentos;

    // Claves para no perder el medicamento elegido de la lista al girar la pantalla (T101)
    private static final String ESTADO_NOMBRE_COMUN = "nombreComun";
    private static final String ESTADO_DOSIS_COMUN = "dosisComun";
    private static final String ESTADO_FORMA_COMUN = "formaComun";

    private AutoCompleteTextView etNombre;
    private EditText etDosis;
    private TextView tvAvisoDosis;

    // Medicamento elegido de la lista de comunes (null si se escribe a mano o se está editando)
    private MedicamentoComun sugerenciaElegida;

    private Button btnGuardar;

    // La foto en Base64 (la rellenaremos en el paso 4)
    private String imagenBase64 = "";

    private String idEditando;
    private ImageView ivFoto;

    // Abre la cámara y guarda la foto en grande, para poder leer el texto de la caja (T132)
    private final ActivityResultLauncher<Uri> lanzarCamara =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), hecha -> {
                if (hecha) leerCaja();
            });

    // Abre el selector de fotos de Android (no necesita permisos)
    private final ActivityResultLauncher<PickVisualMediaRequest> lanzarGaleria =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) ponerFoto(FotoUtils.leerDeGaleria(this, uri));
            });

    // Pide el permiso de cámara. Si lo acepta, abre la cámara
    private final ActivityResultLauncher<String> pedirPermisoCamara =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), aceptado -> {
                if (aceptado) {
                    lanzarCamara.launch(uriFotoCaja());
                } else {
                    Toast.makeText(this, R.string.foto_sin_permiso, Toast.LENGTH_LONG).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_medicamento);
        // Si nos pasan un id, estamos editando; si no, es uno nuevo
        idEditando = getIntent().getStringExtra(EXTRA_ID);
        BarraAcciones.configurar(this,
                idEditando == null ? R.string.med_titulo_nuevo : R.string.med_titulo_editar,
                true, 0);

        // Sin sesión no sabemos de quién es el medicamento
        FirebaseUser usuario = FirebaseAuth.getInstance().getCurrentUser();
        if (usuario == null) {
            Toast.makeText(this, R.string.med_sin_sesion, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        refMedicamentos = FirebaseDatabase.getInstance(DB_URL)
                .getReference("medicamentos")
                .child(PacienteActivo.uidDatos(this));

        etNombre = findViewById(R.id.etNombreMed);
        etDosis = findViewById(R.id.etDosisMed);
        btnGuardar = findViewById(R.id.btnGuardarMed);
        ivFoto = findViewById(R.id.ivFotoMed);
        tvAvisoDosis = findViewById(R.id.tvAvisoDosisMed);

        prepararListaComunes();
        if (savedInstanceState != null) recuperarSugerencia(savedInstanceState);

        findViewById(R.id.btnCamara).setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED) {
                lanzarCamara.launch(uriFotoCaja());
            } else {
                pedirPermisoCamara.launch(Manifest.permission.CAMERA);
            }
        });
        findViewById(R.id.btnGaleria).setOnClickListener(v ->
                lanzarGaleria.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));

        btnGuardar.setOnClickListener(v -> guardar());
        if (idEditando != null) {
            cargarMedicamento();

            // El botón de borrar solo tiene sentido si el medicamento ya existe
            Button btnBorrar = findViewById(R.id.btnBorrarMed);
            btnBorrar.setVisibility(View.VISIBLE);
            btnBorrar.setOnClickListener(v -> confirmarBorrado());
        }
    }

    private void guardar() {
        String nombre = etNombre.getText().toString().trim();
        String dosis = etDosis.getText().toString().trim();

        // Comprobamos que no falte nada
        if (nombre.isEmpty()) {
            etNombre.setError(getString(R.string.med_error_nombre));
            etNombre.requestFocus();
            return;
        }
        if (dosis.isEmpty()) {
            etDosis.setError(getString(R.string.med_error_dosis));
            etDosis.requestFocus();
            return;
        }

        // push() crea un id único para el medicamento nuevo
        // Si editamos usamos el mismo id (se sobrescribe); si es nuevo, push() crea uno
        String id = (idEditando != null) ? idEditando : refMedicamentos.push().getKey();
        Medicamento med = new Medicamento(id, nombre, dosis, imagenBase64);

        btnGuardar.setEnabled(false); // evita guardarlo dos veces si se pulsa rápido
        refMedicamentos.child(id).setValue(med)
                .addOnSuccessListener(r -> {
                    Toast.makeText(this, R.string.med_guardado, Toast.LENGTH_SHORT).show();
                    finish(); // volvemos a la lista
                })
                .addOnFailureListener(e -> {
                    btnGuardar.setEnabled(true);
                    Toast.makeText(this, getString(R.string.med_error_guardar, e.getMessage()),
                            Toast.LENGTH_LONG).show();
                });
    }


    /**
     * T101: el campo "Nombre" ofrece la lista de medicamentos comunes.
     * Se puede elegir uno (rellena nombre y dosis) o escribir otro que no esté.
     */
    @SuppressLint("ClickableViewAccessibility") // el clic se atiende también con setOnClickListener
    private void prepararListaComunes() {
        etNombre.setAdapter(new SugerenciasMedicamentoAdapter(this, CatalogoMedicamentos.cargar(this)));

        // Al tocar el campo se abre la lista, aunque todavía no se haya escrito nada
        etNombre.setOnTouchListener((v, evento) -> {
            if (evento.getAction() == MotionEvent.ACTION_UP) mostrarListaComunes();
            return false; // el campo sigue funcionando como siempre (cursor, teclado...)
        });
        // Con TalkBack el toque llega como un clic
        etNombre.setOnClickListener(v -> mostrarListaComunes());

        etNombre.setOnItemClickListener((padre, vista, posicion, id) ->
                rellenarDesdeLista((MedicamentoComun) padre.getItemAtPosition(posicion)));

        etNombre.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int inicio, int antes, int despues) { }

            @Override
            public void onTextChanged(CharSequence s, int inicio, int antes, int despues) { }

            @Override
            public void afterTextChanged(Editable s) {
                comprobarNombreCambiado();
            }
        });
    }

    /** Abre el desplegable con los medicamentos que encajan con lo escrito (todos si está vacío). */
    private void mostrarListaComunes() {
        if (etNombre.getAdapter() == null || etNombre.isPopupShowing()) return;
        SugerenciasMedicamentoAdapter adaptador = (SugerenciasMedicamentoAdapter) etNombre.getAdapter();
        adaptador.getFilter().filter(etNombre.getText(), encontrados -> {
            if (encontrados > 0 && etNombre.hasFocus() && !isFinishing()) {
                etNombre.showDropDown();
            }
        });
    }

    /** Rellena nombre y dosis con el medicamento elegido. Los dos se pueden cambiar después. */
    private void rellenarDesdeLista(MedicamentoComun med) {
        // El nombre ya lo ha escrito el desplegable; aquí se apunta cuál es y se pone la dosis
        sugerenciaElegida = med;
        etNombre.setError(null);
        etDosis.setText(med.getDosis());
        etDosis.setError(null);
        tvAvisoDosis.setVisibility(View.VISIBLE);
    }

    /**
     * Si se cambia el nombre después de elegirlo de la lista, la dosis ya no es de ese medicamento.
     * Si nadie la ha tocado, se borra para no guardarla por error. Si el usuario la cambió, se respeta.
     */
    private void comprobarNombreCambiado() {
        if (sugerenciaElegida == null) return;
        String nombreActual = CatalogoMedicamentos.normalizar(etNombre.getText().toString());
        if (nombreActual.equals(CatalogoMedicamentos.normalizar(sugerenciaElegida.getNombre()))) return;

        if (etDosis.getText().toString().trim().equals(sugerenciaElegida.getDosis())) {
            etDosis.setText("");
        }
        sugerenciaElegida = null;
        tvAvisoDosis.setVisibility(View.GONE);
    }

    @Override
    protected void onSaveInstanceState(Bundle estado) {
        super.onSaveInstanceState(estado);
        if (sugerenciaElegida != null) {
            estado.putString(ESTADO_NOMBRE_COMUN, sugerenciaElegida.getNombre());
            estado.putString(ESTADO_DOSIS_COMUN, sugerenciaElegida.getDosis());
            estado.putString(ESTADO_FORMA_COMUN, sugerenciaElegida.getForma());
        }
    }

    /** Tras girar la pantalla, vuelve a apuntar qué medicamento se eligió de la lista. */
    private void recuperarSugerencia(Bundle estado) {
        String nombre = estado.getString(ESTADO_NOMBRE_COMUN);
        String dosis = estado.getString(ESTADO_DOSIS_COMUN);
        if (nombre == null || dosis == null) return;
        sugerenciaElegida = new MedicamentoComun(nombre, dosis, estado.getString(ESTADO_FORMA_COMUN, ""));
        tvAvisoDosis.setVisibility(View.VISIBLE);
    }
    /** T132: dónde guarda la cámara la foto de la caja. Siempre es el mismo archivo temporal. */
    private Uri uriFotoCaja() {
        File carpeta = new File(getCacheDir(), "fotos_caja");
        carpeta.mkdirs();
        return FileProvider.getUriForFile(this, getPackageName() + ".fileprovider",
                new File(carpeta, "caja.jpg"));
    }

    /** T132: enseña la foto de la caja y rellena el nombre. La dosis se escribe a mano. */
    private void leerCaja() {
        Uri uri = uriFotoCaja();
        ponerFoto(FotoUtils.leerDeGaleria(this, uri));
        Toast.makeText(this, R.string.med_leyendo, Toast.LENGTH_SHORT).show();

        LectorCaja.leerNombre(this, uri, nombre -> {
            if (isFinishing() || isDestroyed()) return;
            if (nombre.isEmpty()) {
                Toast.makeText(this, R.string.med_caja_no_leida, Toast.LENGTH_LONG).show();
                return;
            }
            etNombre.setText(nombre, false); // false: no abre la lista de comunes
            etNombre.setError(null);
            Toast.makeText(this, R.string.med_caja_leida, Toast.LENGTH_LONG).show();
        });
    }
    /** Guarda la foto elegida en Base64 y la enseña en la tarjeta. */
    private void ponerFoto(Bitmap foto) {
        if (foto == null) {
            Toast.makeText(this, R.string.med_error_foto, Toast.LENGTH_SHORT).show();
            return;
        }
        imagenBase64 = FotoUtils.aBase64(foto);
        mostrarFoto(foto);
    }

    /** Quita el icono gris de ejemplo y pone la foto ocupando toda la tarjeta. */
    private void mostrarFoto(Bitmap foto) {
        ivFoto.setImageTintList(null);
        ivFoto.setPadding(0, 0, 0, 0);
        ivFoto.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivFoto.setImageBitmap(foto);
    }
    /** Lee el medicamento de Firebase y rellena el formulario con sus datos. */
    private void cargarMedicamento() {
        refMedicamentos.child(idEditando).get()
                .addOnSuccessListener(datos -> {
                    Medicamento med = datos.getValue(Medicamento.class);
                    if (med == null) {
                        Toast.makeText(this, R.string.med_error_cargar, Toast.LENGTH_SHORT).show();
                        finish();
                        return;
                    }
                    // Son los datos guardados: no vienen de la lista y no se abre el desplegable
                    sugerenciaElegida = null;
                    tvAvisoDosis.setVisibility(View.GONE);
                    etNombre.setText(med.getNombre(), false);
                    etDosis.setText(med.getDosis());


                    // Conservamos la foto que ya tenía (si no se cambia, se vuelve a guardar la misma)
                    imagenBase64 = med.getImagenBase64() != null ? med.getImagenBase64() : "";
                    Bitmap foto = FotoUtils.deBase64(imagenBase64);
                    if (foto != null) mostrarFoto(foto);
                })
                .addOnFailureListener(e -> {
                    Toast.makeText(this, R.string.med_error_cargar, Toast.LENGTH_SHORT).show();
                    finish();
                });
    }

    /** Pregunta antes de borrar, porque no se puede deshacer. */
    private void confirmarBorrado() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.med_borrar_titulo)
                .setMessage(getString(R.string.med_borrar_mensaje, etNombre.getText().toString().trim()))
                .setNegativeButton(R.string.med_cancelar, null)
                .setPositiveButton(R.string.med_borrar_si, (dialogo, boton) -> borrar())
                .show();
    }

    /** Borra el medicamento de Firebase y vuelve a la lista. */
    private void borrar() {
        refMedicamentos.child(idEditando).removeValue()
                .addOnSuccessListener(r -> {
                    Toast.makeText(this, R.string.med_borrado, Toast.LENGTH_SHORT).show();
                    finish();
                })
                .addOnFailureListener(e ->
                        Toast.makeText(this, getString(R.string.med_error_borrar, e.getMessage()),
                                Toast.LENGTH_LONG).show());
    }
}