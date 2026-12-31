package com.equipo5.pillsense;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.widget.Button;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.splashscreen.SplashScreenViewProvider;
import androidx.core.view.ViewCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.auth.FirebaseAuth;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "PillSense";

    // Splash screen (T120): duración del latido del logo y de la salida (ms)
    private static final long SPLASH_LATIDO_MS = 400;
    private static final long SPLASH_SALIDA_MS = 200;
    // Tiempo máximo esperando el rol antes de avisar de que no hay conexión
    private static final long ESPERA_ROL_MS = 5000;
    private static final String ESTADO_ESPERANDO = "esperandoConexion";
    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    private DatabaseReference db;
    private SplashScreenViewProvider splashVisible;   // la splash que sigue puesta con sesión
    private boolean esperandoConexion = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Si ya hay una sesión iniciada no se enseña esta pantalla, sino la que toca según el rol
        final boolean haySesion = FirebaseAuth.getInstance().getCurrentUser() != null;

        // Splash screen (T031, T120)
        SplashScreen splash = SplashScreen.installSplashScreen(this);
        splash.setOnExitAnimationListener(proveedor -> animarSplash(proveedor, haySesion));

        super.onCreate(savedInstanceState);

        if (haySesion) {
            // Mismo fondo que la splash, por si se gira el móvil mientras se lee el rol
            getWindow().setBackgroundDrawableResource(R.color.splash_fondo);
            Navegacion.abrirPantallaInicio(this);
            if (savedInstanceState != null && savedInstanceState.getBoolean(ESTADO_ESPERANDO)) {
                mostrarEsperaConexion();
            } else {
                getWindow().getDecorView().postDelayed(this::mostrarEsperaConexion, ESPERA_ROL_MS);
            }
            return;
        }

        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_main);

        // Barra de acciones: nombre de la app y menú (⋮) con "Acerca de"
        MaterialToolbar barra = BarraAcciones.configurar(this, R.string.app_name, false, R.menu.menu_principal);
        if (barra != null) {
            barra.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.accion_acerca_de) {
                    startActivity(new Intent(MainActivity.this, AcercaDeActivity.class));
                    return true;
                }
                return false;
            });
        }

        // Conexión con la base de datos
        db = FirebaseDatabase.getInstance(DB_URL).getReference();

        Button btnIniciarSesion = findViewById(R.id.btnIniciarSesion);
        Button btnRegistrarse = findViewById(R.id.btnRegistrarse);

        if (btnIniciarSesion != null) {
            btnIniciarSesion.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, LoginActivity.class)));
        }

        if (btnRegistrarse != null) {
            btnRegistrarse.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, RegistroActivity.class)));
        }
    }

    /**
     * El logo da un latido corto en cuanto la App está lista, sin esperas fijas. Sin sesión, la
     * splash se desvanece y deja ver esta pantalla. Con sesión se queda puesta mientras Navegacion
     * lee el rol, y desaparece al abrirse la pantalla principal (así no se ve una pantalla vacía)
     * o, si el rol tarda demasiado, al avisar de que no hay conexión.
     */
    private void animarSplash(SplashScreenViewProvider proveedor, boolean haySesion) {
        // La librería acaba de poner las barras del sistema con los colores del tema
        if (haySesion && !esperandoConexion) {
            EdgeToEdge.enable(this);
        } else {
            BarraAcciones.prepararVentana(this);
        }

        View icono = null;
        try {
            icono = proveedor.getIconView();
        } catch (NullPointerException e) {
            // En Android 12, al abrir la App desde el widget (T130) no hay icono, y esta versión de
            // la librería falla en vez de devolver null
        }
        if (icono != null) {
            ObjectAnimator.ofPropertyValuesHolder(icono,
                            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.15f, 1f),
                            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.15f, 1f))
                    .setDuration(SPLASH_LATIDO_MS)
                    .start();
        }

        if (haySesion && !esperandoConexion) {
            splashVisible = proveedor;
        } else {
            quitarSplash(proveedor, icono != null ? SPLASH_LATIDO_MS : 0);
        }
    }

    private void quitarSplash(SplashScreenViewProvider proveedor, long retraso) {
        proveedor.getView().animate().alpha(0f)
                .setStartDelay(retraso)
                .setDuration(SPLASH_SALIDA_MS)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    proveedor.remove();
                    // Al quitarla, la librería vuelve a cambiar los iconos de la barra de estado
                    BarraAcciones.prepararVentana(this);
                })
                .start();
    }

    /**
     * El rol no ha llegado a tiempo: se quita la splash y se avisa. La sesión sigue abierta y la
     * consulta de Navegacion sigue pendiente: Firebase la responde sola al volver la conexión, y
     * entonces se abre la pantalla que toca. Por eso "Reintentar" no hace una segunda consulta.
     */
    private void mostrarEsperaConexion() {
        if (isFinishing() || isDestroyed()) return;
        esperandoConexion = true;

        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_espera_conexion);
        BarraAcciones.configurar(this, R.string.app_name, false, 0);
        // La ventana ya estaba en pantalla: hay que volver a pedir los márgenes de las barras
        ViewCompat.requestApplyInsets(findViewById(R.id.main));

        Button btnReintentar = findViewById(R.id.btnReintentar);
        btnReintentar.setOnClickListener(v -> {
            btnReintentar.setEnabled(false);
            btnReintentar.setText(R.string.espera_conectando);
            // Conecta ya, sin esperar al siguiente intento automático
            FirebaseDatabase bd = FirebaseDatabase.getInstance(DB_URL);
            bd.goOffline();
            bd.goOnline();
            btnReintentar.postDelayed(() -> {
                btnReintentar.setEnabled(true);
                btnReintentar.setText(R.string.espera_reintentar);
            }, ESPERA_ROL_MS);
        });

        if (splashVisible != null) {
            quitarSplash(splashVisible, 0);
            splashVisible = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(ESTADO_ESPERANDO, esperandoConexion);
    }
}
