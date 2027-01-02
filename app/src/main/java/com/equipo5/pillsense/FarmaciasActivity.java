package com.equipo5.pillsense;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.tasks.CancellationTokenSource;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class FarmaciasActivity extends AppCompatActivity implements OnMapReadyCallback {

    private static final int CODIGO_PERMISO_UBICACION = 119;
    // Ubicación por defecto si el usuario deniega el GPS (Gandía centro)
    private static final LatLng UBICACION_POR_DEFECTO = new LatLng(38.9675, -0.1815);
    private static final int RADIO_BUSQUEDA_METROS = 5000; // 5 km para cubrir pueblos
    private LatLng ultimaZonaBuscada = null;

    private GoogleMap mMap;
    private FusedLocationProviderClient fusedLocationClient;
    private boolean volviendoDeAjustes = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BarraAcciones.prepararVentanaSinBarra(this);
        setContentView(R.layout.activity_farmacias);

        // Baja el texto superior para que no se solape con los iconos de la barra de estado
        View tvInfo = findViewById(R.id.tvInfoFarmacias);
        if (tvInfo != null) {
            int paddingArribaOriginal = tvInfo.getPaddingTop();
            ViewCompat.setOnApplyWindowInsetsListener(tvInfo, (v, insets) -> {
                Insets barras = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(v.getPaddingLeft(), paddingArribaOriginal + barras.top,
                        v.getPaddingRight(), v.getPaddingBottom());
                return insets;
            });
        }

        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle("Farmacias cercanas");
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.mapaFarmacias);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        mMap.getUiSettings().setZoomControlsEnabled(true);

        // Al tocar el globo de un marcador, se abre la ruta en Google Maps
        mMap.setOnInfoWindowClickListener(marker -> {
            LatLng pos = marker.getPosition();
            abrirRutaEnGoogleMaps(pos.latitude, pos.longitude, marker.getTitle());
        });

        // Permite también tocar cualquier icono propio del mapa (como "Farmacia del Paseo 24h")
        mMap.setOnPoiClickListener(poi -> {
            String nombre = poi.name;
            LatLng pos = poi.latLng;
            new AlertDialog.Builder(this)
                    .setTitle(nombre)
                    .setMessage("¿Quieres abrir la ruta hacia este lugar en Google Maps?")
                    .setPositiveButton("Cómo llegar", (d, w) ->
                            abrirRutaEnGoogleMaps(pos.latitude, pos.longitude, nombre))
                    .setNegativeButton("Cancelar", null)
                    .show();
        });

        mMap.setOnMarkerClickListener(marker -> {
            marker.showInfoWindow();
            return false;
        });

        // Si el usuario mueve el mapa manualmente (incluso sin permiso de GPS),
        // busca las farmacias reales de la nueva zona visible
        mMap.setOnCameraIdleListener(() -> {
            LatLng centroActual = mMap.getCameraPosition().target;
            if (debeRecargarZona(centroActual)) {
                ultimaZonaBuscada = centroActual;
                cargarFarmaciasReales(centroActual, false);
            }
        });

        comprobarPermisoUbicacion();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (volviendoDeAjustes && mMap != null) {
            volviendoDeAjustes = false;
            comprobarPermisoUbicacion();
        }
    }

    private void comprobarPermisoUbicacion() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            activarUbicacionYCentrar();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    CODIGO_PERMISO_UBICACION
            );
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != CODIGO_PERMISO_UBICACION) return;

        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            activarUbicacionYCentrar();
        } else {
            boolean denegadoPermanente = !ActivityCompat.shouldShowRequestPermissionRationale(
                    this, Manifest.permission.ACCESS_FINE_LOCATION);

            if (denegadoPermanente) {
                mostrarDialogoAjustes();
            } else {
                mostrarDialogoExplicacion();
            }
        }
    }

    private void mostrarDialogoExplicacion() {
        new AlertDialog.Builder(this)
                .setTitle("Permiso de ubicación necesario")
                .setMessage("Necesitamos tu ubicación para mostrarte en el mapa las farmacias más cercanas cuando se te acaben las pastillas.")
                .setPositiveButton("Reintentar", (d, w) -> comprobarPermisoUbicacion())
                .setNegativeButton("Ver mapa por defecto", (d, w) -> {
                    ultimaZonaBuscada = UBICACION_POR_DEFECTO;
                    cargarFarmaciasReales(UBICACION_POR_DEFECTO, true);
                })
                .show();
    }

    private void mostrarDialogoAjustes() {
        new AlertDialog.Builder(this)
                .setTitle("Permiso denegado")
                .setMessage("Has desactivado el permiso de ubicación. Actívalo en Ajustes de la App para centrar el mapa en tu posición actual.")
                .setPositiveButton("Abrir Ajustes", (d, w) -> {
                    volviendoDeAjustes = true;
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    intent.setData(Uri.fromParts("package", getPackageName(), null));
                    startActivity(intent);
                })
                .setNegativeButton("Ver mapa por defecto", (d, w) -> {
                    ultimaZonaBuscada = UBICACION_POR_DEFECTO;
                    cargarFarmaciasReales(UBICACION_POR_DEFECTO, true);
                })
                .show();
    }

    @SuppressLint("MissingPermission")
    private void activarUbicacionYCentrar() {
        if (mMap == null) return;
        mMap.setMyLocationEnabled(true);

        fusedLocationClient.getLastLocation()
                .addOnSuccessListener(this, location -> {
                    if (location != null) {
                        LatLng miPos = new LatLng(location.getLatitude(), location.getLongitude());
                        ultimaZonaBuscada = miPos;
                        cargarFarmaciasReales(miPos, true);
                    } else {
                        // Si no hay ubicación en caché, pedimos una lectura fresca del GPS
                        CancellationTokenSource cts = new CancellationTokenSource();
                        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.getToken())
                                .addOnSuccessListener(this, freshLocation -> {
                                    if (freshLocation != null) {
                                        LatLng miPos = new LatLng(freshLocation.getLatitude(), freshLocation.getLongitude());
                                        ultimaZonaBuscada = miPos;
                                        cargarFarmaciasReales(miPos, true);
                                    } else {
                                        Toast.makeText(this, "No se pudo obtener tu GPS. Mueve el mapa a tu zona.", Toast.LENGTH_LONG).show();
                                        ultimaZonaBuscada = UBICACION_POR_DEFECTO;
                                        cargarFarmaciasReales(UBICACION_POR_DEFECTO, true);
                                    }
                                })
                                .addOnFailureListener(e -> {
                                    ultimaZonaBuscada = UBICACION_POR_DEFECTO;
                                    cargarFarmaciasReales(UBICACION_POR_DEFECTO, true);
                                });
                    }
                })
                .addOnFailureListener(e -> {
                    ultimaZonaBuscada = UBICACION_POR_DEFECTO;
                    cargarFarmaciasReales(UBICACION_POR_DEFECTO, true);
                });
    }

    private boolean debeRecargarZona(LatLng nuevoCentro) {
        if (ultimaZonaBuscada == null) return false;
        float[] distancia = new float[1];
        android.location.Location.distanceBetween(
                ultimaZonaBuscada.latitude, ultimaZonaBuscada.longitude,
                nuevoCentro.latitude, nuevoCentro.longitude,
                distancia
        );
        // Solo vuelve a consultar a la API si se ha desplazado más de 1.5 km
        return distancia[0] > 1500;
    }

    /**
     * Consulta farmacias REALES en OpenStreetMap (Overpass API) en un radio de 5 km.
     * No requiere API Key adicional ni costes de facturación.
     */
    private void cargarFarmaciasReales(LatLng centro, boolean moverCamara) {
        if (mMap == null) return;
        mMap.clear();
        if (moverCamara) {
            mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(centro, 14f));
        }

        new Thread(() -> {
            try {
                String query = "[out:json][timeout:15];"
                        + "(node[\"amenity\"=\"pharmacy\"](around:" + RADIO_BUSQUEDA_METROS + ","
                        + centro.latitude + "," + centro.longitude + ");"
                        + "way[\"amenity\"=\"pharmacy\"](around:" + RADIO_BUSQUEDA_METROS + ","
                        + centro.latitude + "," + centro.longitude + "););"
                        + "out center;";

                String urlStr = "https://overpass-api.de/api/interpreter?data="
                        + URLEncoder.encode(query, StandardCharsets.UTF_8.name());

                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("User-Agent", "PillSenseApp/1.0");

                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder respuesta = new StringBuilder();
                String linea;
                while ((linea = reader.readLine()) != null) {
                    respuesta.append(linea);
                }
                reader.close();
                conn.disconnect();

                JSONObject json = new JSONObject(respuesta.toString());
                JSONArray elements = json.getJSONArray("elements");

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || mMap == null) return;

                    int contador = 0;
                    for (int i = 0; i < elements.length(); i++) {
                        try {
                            JSONObject el = elements.getJSONObject(i);
                            double lat, lng;
                            if (el.has("lat") && el.has("lon")) {
                                lat = el.getDouble("lat");
                                lng = el.getDouble("lon");
                            } else if (el.has("center")) {
                                JSONObject c = el.getJSONObject("center");
                                lat = c.getDouble("lat");
                                lng = c.getDouble("lon");
                            } else {
                                continue;
                            }

                            JSONObject tags = el.optJSONObject("tags");
                            String nombre = (tags != null && tags.has("name"))
                                    ? tags.getString("name")
                                    : "Farmacia";

                            agregarFarmacia(nombre, lat, lng);
                            contador++;
                        } catch (Exception ignored) {
                        }
                    }

                    if (contador == 0) {
                        Toast.makeText(this, "No se encontraron farmacias en 5 km", Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, "Error al cargar farmacias cercanas", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void agregarFarmacia(String nombre, double lat, double lng) {
        Marker m = mMap.addMarker(new MarkerOptions()
                .position(new LatLng(lat, lng))
                .title(nombre)
                .snippet("Toca aquí para ver la ruta en Google Maps"));
        if (m != null) {
            m.setTag(nombre);
        }
    }

    private void abrirRutaEnGoogleMaps(double lat, double lng, String nombre) {
        Uri uriRuta = Uri.parse("google.navigation:q=" + lat + "," + lng);
        Intent mapIntent = new Intent(Intent.ACTION_VIEW, uriRuta);
        mapIntent.setPackage("com.google.android.apps.maps");

        if (mapIntent.resolveActivity(getPackageManager()) != null) {
            startActivity(mapIntent);
        } else {
            Uri uriWeb = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + lat + "," + lng);
            startActivity(new Intent(Intent.ACTION_VIEW, uriWeb));
            Toast.makeText(this, "Abriendo ruta hacia " + nombre, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}