package com.equipo5.pillsense;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Exportar el historial a PDF (T103): pregunta si compartir o guardar y hace el resto.
 *
 * - Compartir: el PDF se escribe en la caché de la App (carpeta historial_pdf, la única
 *   que expone el FileProvider) y se abre el menú de compartir de Android.
 * - Guardar: el usuario elige dónde con el selector de archivos del sistema (Storage
 *   Access Framework). No hace falta pedir ningún permiso de almacenamiento.
 *
 * Nada sale del móvil si el usuario no lo elige: el PDF solo se comparte cuando pulsa
 * "Compartir" y escoge una App.
 *
 * Se crea como campo del fragment, porque registerForActivityResult tiene que llamarse
 * antes de que el fragment se cree.
 */
public class ExportadorHistorialPdf {

    // Tiene que coincidir con res/xml/file_paths.xml
    private static final String CARPETA = "historial_pdf";
    private static final String TIPO_PDF = "application/pdf";

    // Un solo hilo: los PDF se generan de uno en uno y sin bloquear la pantalla
    private static final ExecutorService HILO = Executors.newSingleThreadExecutor();

    private final Fragment fragment;
    private final ActivityResultLauncher<String> elegirDondeGuardar;
    private final Handler principal = new Handler(Looper.getMainLooper());

    // Datos que esperan a que el usuario elija dónde guardar el PDF
    private GeneradorPdfHistorial.Datos pendientesDeGuardar;
    private boolean trabajando = false;

    public ExportadorHistorialPdf(Fragment fragment) {
        this.fragment = fragment;
        elegirDondeGuardar = fragment.registerForActivityResult(
                new ActivityResultContracts.CreateDocument(TIPO_PDF), this::guardarEn);
    }

    /** Nombre del paciente para la cabecera del PDF, o null si no se sabe. */
    public static String nombrePaciente(Context ctx) {
        if (PacienteActivo.hayElegido(ctx)) {
            String nombre = PacienteActivo.nombre(ctx);
            return (nombre == null || nombre.trim().isEmpty()) ? null : nombre.trim();
        }
        // Sin paciente elegido, los datos son los del propio usuario
        FirebaseUser yo = FirebaseAuth.getInstance().getCurrentUser();
        String nombre = (yo != null) ? yo.getDisplayName() : null;
        return (nombre == null || nombre.trim().isEmpty()) ? null : nombre.trim();
    }

    /** Mensaje corto para el usuario. */
    public void avisar(String texto) {
        if (fragment.isAdded()) {
            Toast.makeText(fragment.requireContext(), texto, Toast.LENGTH_LONG).show();
        }
    }

    /** Pregunta qué hacer con el PDF. Los datos ya vienen comprobados por el fragment. */
    public void exportar(GeneradorPdfHistorial.Datos datos) {
        if (!fragment.isAdded()) return;
        if (trabajando) {
            avisar("Ya se está creando el PDF. Espera un momento");
            return;
        }

        int n = datos.numeroDeFilas();
        new MaterialAlertDialogBuilder(fragment.requireContext())
                .setTitle("Exportar historial a PDF")
                .setMessage("Se van a exportar " + n + (n == 1 ? " toma" : " tomas")
                        + "\n" + datos.periodo + "\nEstado: " + datos.filtro)
                .setPositiveButton("Compartir", (d, w) -> {
                    if (sigueSiendoElPaciente(datos)) compartir(datos);
                })
                .setNeutralButton("Guardar", (d, w) -> {
                    if (sigueSiendoElPaciente(datos)) pedirDondeGuardar(datos);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Última comprobación: que los datos sean del paciente que se está mirando ahora. */
    private boolean sigueSiendoElPaciente(GeneradorPdfHistorial.Datos datos) {
        if (!fragment.isAdded()) return false;
        String uidAhora = PacienteActivo.uidDatos(fragment.requireContext());
        if (uidAhora == null || !uidAhora.equals(datos.uidPaciente)) {
            avisar("Ha cambiado el paciente. Vuelve a exportar el historial");
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------- guardar (SAF)

    private void pedirDondeGuardar(GeneradorPdfHistorial.Datos datos) {
        pendientesDeGuardar = datos;
        try {
            elegirDondeGuardar.launch(datos.nombreArchivo());
        } catch (ActivityNotFoundException e) {
            pendientesDeGuardar = null;
            avisar("Este móvil no tiene una App para guardar archivos");
        }
    }

    /** Vuelve del selector de archivos con el sitio elegido (o null si se canceló). */
    private void guardarEn(Uri destino) {
        GeneradorPdfHistorial.Datos datos = pendientesDeGuardar;
        pendientesDeGuardar = null;
        if (destino == null) return;   // el usuario ha cancelado

        Context app = fragment.requireContext().getApplicationContext();
        if (datos == null) {
            // Android cerró la pantalla mientras se elegía el sitio: el archivo vacío sobra
            borrar(app, destino);
            avisar("No se ha podido guardar el PDF. Vuelve a exportarlo");
            return;
        }

        GeneradorPdfHistorial generador = new GeneradorPdfHistorial(fragment.requireContext());
        trabajando = true;
        HILO.execute(() -> {
            boolean bien;
            try (OutputStream salida = app.getContentResolver().openOutputStream(destino)) {
                if (salida == null) throw new java.io.IOException("Sin salida");
                generador.escribir(datos, salida);
                bien = true;
            } catch (Exception e) {
                bien = false;
                borrar(app, destino);
            }
            final boolean resultado = bien;
            principal.post(() -> {
                trabajando = false;
                avisar(resultado ? "PDF guardado" : "No se ha podido crear el PDF. Inténtalo otra vez");
            });
        });
    }

    private static void borrar(Context app, Uri documento) {
        try {
            DocumentsContract.deleteDocument(app.getContentResolver(), documento);
        } catch (Exception ignorada) {
            // si no se puede borrar, se queda vacío; no es grave
        }
    }

    // ------------------------------------------------------------- compartir

    private void compartir(GeneradorPdfHistorial.Datos datos) {
        Context app = fragment.requireContext().getApplicationContext();
        GeneradorPdfHistorial generador = new GeneradorPdfHistorial(fragment.requireContext());
        trabajando = true;

        HILO.execute(() -> {
            File archivo = null;
            try {
                File carpeta = new File(app.getCacheDir(), CARPETA);
                if (!carpeta.exists() && !carpeta.mkdirs()) throw new java.io.IOException("Sin carpeta");
                // Solo se guarda el último PDF: los anteriores ya no hacen falta
                File[] viejos = carpeta.listFiles();
                if (viejos != null) for (File viejo : viejos) viejo.delete();

                archivo = new File(carpeta, datos.nombreArchivo());
                try (FileOutputStream salida = new FileOutputStream(archivo)) {
                    generador.escribir(datos, salida);
                }
            } catch (Exception e) {
                if (archivo != null) archivo.delete();
                archivo = null;
            }

            final File listo = archivo;
            principal.post(() -> {
                trabajando = false;
                if (listo == null) {
                    avisar("No se ha podido crear el PDF. Inténtalo otra vez");
                    return;
                }
                abrirMenuCompartir(listo);
            });
        });
    }

    private void abrirMenuCompartir(File archivo) {
        if (!fragment.isAdded()) return;
        Context ctx = fragment.requireContext();

        Uri uri;
        try {
            uri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", archivo);
        } catch (IllegalArgumentException e) {
            avisar("No se ha podido crear el PDF. Inténtalo otra vez");
            return;
        }

        Intent enviar = new Intent(Intent.ACTION_SEND);
        enviar.setType(TIPO_PDF);
        enviar.putExtra(Intent.EXTRA_STREAM, uri);
        enviar.putExtra(Intent.EXTRA_SUBJECT, "Historial de tomas - PillSense");
        // Permiso de lectura solo para este archivo y solo para la App que elija el usuario
        enviar.setClipData(ClipData.newRawUri(archivo.getName(), uri));
        enviar.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        try {
            ctx.startActivity(Intent.createChooser(enviar, "Compartir historial"));
        } catch (ActivityNotFoundException e) {
            avisar("No hay ninguna App para compartir el PDF");
        }
    }
}
