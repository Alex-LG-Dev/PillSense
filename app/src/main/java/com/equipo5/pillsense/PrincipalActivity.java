package com.equipo5.pillsense;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.google.android.material.navigation.NavigationView;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

public class PrincipalActivity extends AppCompatActivity {

    // Extras de la notificación de toma olvidada (T071)
    public static final String EXTRA_UID_PACIENTE = "uidPaciente";
    public static final String EXTRA_NOMBRE_PACIENTE = "nombrePaciente";
    public static final String EXTRA_PESTANA = "pestana";
    public static final int PESTANA_HOY = 0;

    private final String[] titulos = {"Hoy", "Pastillero", "Pastillas", "Historial"};
    private final int[] iconos = {
            R.drawable.ic_pestana_hoy,
            R.drawable.ic_pestana_pastillero,
            R.drawable.ic_pestana_pastillas,
            R.drawable.ic_pestana_historial
    };

    // T125: posiciones de titulos e iconos que ve cada uno
    private static final int[] PESTANAS_TODAS = {0, 1, 2, 3};
    private static final int[] PESTANAS_INVITADO = {0, 3};   // solo Hoy e Historial

    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private FirebaseAuth mAuth;
    private DatabaseReference dbUsuarios;
    private String uidMostrado;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentana(this);
        setContentView(R.layout.activity_principal);
        // Baja los botones de arriba (Menú, paciente y Avisos) para que no queden debajo de la hora y la cámara
        View barraSuperior = findViewById(R.id.layoutBotonesSuperiores);
        int paddingArribaOriginal = barraSuperior.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(barraSuperior, (v, insets) -> {
            Insets barras = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), paddingArribaOriginal + barras.top,
                    v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });

        mAuth = FirebaseAuth.getInstance();
        dbUsuarios = FirebaseDatabase.getInstance("https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/").getReference("usuarios");

        drawerLayout = findViewById(R.id.drawer_layout);
        // "Atrás" cierra el menú lateral si está abierto (también con el gesto de deslizar)
        OnBackPressedCallback cerrarMenuAlVolver = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                drawerLayout.closeDrawer(GravityCompat.START);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, cerrarMenuAlVolver);

        if (drawerLayout != null) {
            drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
                @Override
                public void onDrawerOpened(@NonNull View drawerView) {
                    cerrarMenuAlVolver.setEnabled(true);
                }

                @Override
                public void onDrawerClosed(@NonNull View drawerView) {
                    cerrarMenuAlVolver.setEnabled(false);
                }
            });
        }
        navigationView = findViewById(R.id.nav_view);

        ViewPager2 viewPager = findViewById(R.id.viewPager);
        TabLayout tabs = findViewById(R.id.tabs);

        // Vincular el botón superior de "Menú"
        Button btnAbrirMenu = findViewById(R.id.btnAbrirMenu);
        if (btnAbrirMenu != null && drawerLayout != null) {
            btnAbrirMenu.setOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.START));
        }

        // Vincular el botón superior de "Avisos" restaurado
        Button btnAvisos = findViewById(R.id.btnAvisos);
        if (btnAvisos != null) {
            btnAvisos.setOnClickListener(v ->
                    startActivity(new Intent(this, AvisosActivity.class)));
        }
        // Si venimos de la notificación de toma olvidada, se enseña ese paciente
        String uidAviso = getIntent().getStringExtra(EXTRA_UID_PACIENTE);
        if (uidAviso != null) {
            PacienteActivo.elegir(this, uidAviso, getIntent().getStringExtra(EXTRA_NOMBRE_PACIENTE));
        }

        // Avisos de tomas olvidadas: permiso (Android 13+) y token de este móvil
        pedirPermisoNotificaciones();
        TokenFcm.guardar();

        // Paciente activo: se elige desde el menú
        uidMostrado = PacienteActivo.uidDatos(this);
        elegirPrimeroSiNoHayNinguno();
        configurarCabeceraMenu();

        if (navigationView != null) {
            navigationView.setNavigationItemSelectedListener(item -> {
                int id = item.getItemId();
                if (id == R.id.nav_perfil) {
                    startActivity(new Intent(PrincipalActivity.this, PerfilActivity.class));
                } else if (id == R.id.nav_mis_pacientes) {
                    startActivity(new Intent(PrincipalActivity.this, MisPacientesActivity.class));
                } else if (id == R.id.nav_pastillero) {
                    if (viewPager != null) {
                        viewPager.setCurrentItem(1, true);
                    }
                } else if (id == R.id.nav_tutorial) {
                    TutorialActivity.abrirManualmente(PrincipalActivity.this);
                } else if (id == R.id.nav_ayuda) {
                    startActivity(new Intent(PrincipalActivity.this, ManualActivity.class));
                } else if (id == R.id.nav_invitar_familiar) {   // T125
                    startActivity(new Intent(PrincipalActivity.this, InvitarFamiliarActivity.class));
                } else if (id == R.id.nav_acerca_de) {
                    startActivity(new Intent(PrincipalActivity.this, AcercaDeActivity.class));
                } else if (id == R.id.nav_cerrar_sesion) {
                    cerrarSesion();
                }
                drawerLayout.closeDrawer(GravityCompat.START);
                return true;
            });
        }

        // T125: el familiar invitado solo ve las tomas, el historial y los avisos
        boolean invitado = Roles.esInvitado(this);
        int[] pestanas = invitado ? PESTANAS_INVITADO : PESTANAS_TODAS;
        if (navigationView != null && invitado) {
            int[] ocultas = {R.id.nav_mis_pacientes, R.id.nav_pastillero, R.id.nav_tutorial,
                    R.id.nav_ayuda, R.id.nav_invitar_familiar};
            for (int opcion : ocultas) {
                navigationView.getMenu().findItem(opcion).setVisible(false);
            }
        }

        if (viewPager != null) {
            viewPager.setAdapter(new PestanasAdapter(this, pestanas));
        }

        if (tabs != null && viewPager != null) {
            new TabLayoutMediator(tabs, viewPager, (tab, posicion) -> {
                tab.setText(titulos[pestanas[posicion]]);
                tab.setIcon(iconos[pestanas[posicion]]);
            }).attach();
        }

        if (viewPager != null) {
            // T125: el invitado siempre empieza en "Hoy" (no tiene la pestaña Pastillero)
            viewPager.setCurrentItem(invitado ? PESTANA_HOY
                    : getIntent().getIntExtra(EXTRA_PESTANA, PESTANA_HOY), false);
        }

        // Muestra el tutorial solo la primera vez que entra este usuario (T107)
        // T125: el tutorial explica cosas que el familiar invitado no puede hacer
        if (!invitado) TutorialActivity.mostrarSiEsPrimeraVez(this);
    }

    /** Pedir permiso para enseñar notificaciones (Android 13 o superior). */
    private void pedirPermisoNotificaciones() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return;
        if (androidx.core.content.ContextCompat.checkSelfPermission(this,
                android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        androidx.core.app.ActivityCompat.requestPermissions(this,
                new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    private void configurarCabeceraMenu() {
        if (navigationView == null) return;
        View headerView = navigationView.getHeaderView(0);
        if (headerView == null) return;

        TextView tvNombreUsuario = headerView.findViewById(R.id.tvNombreUsuarioMenu);
        TextView tvCorreoMenu = headerView.findViewById(R.id.tvCorreoMenu);
        TextView tvRolMenu = headerView.findViewById(R.id.tvRolMenu);
        ImageView ivFotoPerfil = headerView.findViewById(R.id.ivFotoPerfilMenu);
        TextView btnCerrarMenu = headerView.findViewById(R.id.btnCerrarMenu);

        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser != null) {
            if (tvNombreUsuario != null && currentUser.getDisplayName() != null) {
                tvNombreUsuario.setText(currentUser.getDisplayName());
            }
            if (tvCorreoMenu != null && currentUser.getEmail() != null) {
                tvCorreoMenu.setText(currentUser.getEmail());
            }
            // Si el usuario ha puesto su foto (T037), se ve en lugar de la de Google/Facebook
            if (ivFotoPerfil != null) {
                dbUsuarios.child(currentUser.getUid()).child("foto").get().addOnSuccessListener(datos -> {
                    if (isFinishing() || isDestroyed()) return;
                    Bitmap foto = FotoUtils.deBase64(datos.getValue(String.class));
                    if (foto != null) {
                        Glide.with(this).load(foto).circleCrop().into(ivFotoPerfil);
                    }
                });
            }

            if (tvRolMenu != null) {
                dbUsuarios.child(currentUser.getUid()).child("rol").get().addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {   // T128: el aviso de batería es solo para el cuidador
                        AvisoBateria.rolLeido(getApplicationContext(), currentUser.getUid(),
                                task.getResult().getValue(String.class));
                    }
                    if (task.isSuccessful() && task.getResult().exists()) {
                        String rol = task.getResult().getValue(String.class);
                        if (rol != null) {
                            String rolCapitalizado = rol.substring(0, 1).toUpperCase() + rol.substring(1);
                            tvRolMenu.setText(rolCapitalizado);
                        }
                    }
                });
            }
        }

        if (btnCerrarMenu != null) {
            btnCerrarMenu.setOnClickListener(v -> drawerLayout.closeDrawer(GravityCompat.START));
        }
    }

    /** Al volver a esta pantalla (por ejemplo, desde "Mis pacientes"): si ha cambiado el paciente, recargamos. */
    @Override
    protected void onResume() {
        super.onResume();
        configurarCabeceraMenu();   // por si ha cambiado la foto o el nombre
        String uidAhora = PacienteActivo.uidDatos(this);
        if (uidAhora != null && !uidAhora.equals(uidMostrado)) {
            recreate();   // vuelve a cargar todas las pestañas con el paciente nuevo
        }
    }

    /** T130: al salir de la App (o de esta pantalla), el widget se pone al día. */
    @Override
    protected void onStop() {
        ProximaTomaWidget.pedirActualizacion(this);
        super.onStop();
    }

    /** Si todavía no ha elegido ninguno pero tiene pacientes, elegimos el primero automáticamente. */
    private void elegirPrimeroSiNoHayNinguno() {
        if (PacienteActivo.hayElegido(this)) return;
        FirebaseUser yo = mAuth.getCurrentUser();
        if (yo == null) return;

        dbUsuarios.child(yo.getUid()).child("pacientes").get().addOnSuccessListener(datos -> {
            for (DataSnapshot paciente : datos.getChildren()) {
                PacienteActivo.elegir(this, paciente.getKey(), paciente.getValue(String.class));
                recreate();
                return;   // solo el primero
            }
        });
    }

    private void cerrarSesion() {
        PacienteActivo.olvidar(this);
        Roles.olvidar(this);   // T125
        // Este móvil deja de recibir avisos de esta cuenta; después se cierra la sesión
        TokenFcm.borrar(this::terminarCierreSesion);
    }

    private void terminarCierreSesion() {
        mAuth.signOut();
        ProximaTomaWidget.sesionCerrada(this);   // T130
        AvisoBateria.sesionCerrada(this);   // T128
        SharedPreferences preferencias = getSharedPreferences("PillSensePrefs", Context.MODE_PRIVATE);
        preferencias.edit().putBoolean("mantener_sesion", false).apply();

        Intent intent = new Intent(PrincipalActivity.this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}