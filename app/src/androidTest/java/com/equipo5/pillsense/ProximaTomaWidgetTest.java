package com.equipo5.pillsense;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** T130: datos guardados del widget y lo que se pinta. No se conecta a Firebase. */
@RunWith(AndroidJUnit4.class)
public class ProximaTomaWidgetTest {

    private static final long AHORA = 1_800_000_000_000L;
    private static final String HOY = "2027-01-15";
    private static final List<Toma> TOMAS = Arrays.asList(
            new Toma("t1", "m1", "Paracetamol", 2, "14:00", "15:00"),
            new Toma("t2", "m2", "Ibuprofeno", 2, "14:00", null));

    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void limpiar() {
        DatosWidget.borrar(ctx);
    }

    private static EstadoWidget.Datos datos(String nombrePaciente) {
        return new EstadoWidget.Datos("cuid", "ana", nombrePaciente, HOY, AHORA,
                TOMAS, Collections.singleton("t9"));
    }

    @Test
    public void loGuardadoVuelveIgual() {
        DatosWidget.guardar(ctx, DatosWidget.epoca(ctx), datos("Ana Pérez"));

        EstadoWidget.Datos leidos = DatosWidget.leer(ctx);
        assertEquals("cuid", leidos.uidSesion);
        assertEquals("ana", leidos.uidPaciente);
        assertEquals("Ana Pérez", leidos.nombrePaciente);
        assertEquals(HOY, leidos.fecha);
        assertEquals(AHORA, leidos.actualizado);
        assertEquals(Collections.singleton("t9"), leidos.cerradas);
        assertEquals(2, leidos.tomas.size());
        assertEquals("t1", leidos.tomas.get(0).getId());
        assertEquals("Paracetamol", leidos.tomas.get(0).getNombreMedicamento());
        assertEquals(2, leidos.tomas.get(0).getCajon());
        assertEquals("15:00", leidos.tomas.get(0).getHoraLimite());
        assertNull(leidos.tomas.get(1).getHoraLimite());
        assertEquals(EstadoWidget.Lectura.BIEN, DatosWidget.lectura(ctx));
    }

    @Test
    public void unaLecturaAnteriorAlBorradoNoSeGuarda() {
        int epocaVieja = DatosWidget.epoca(ctx);
        DatosWidget.borrar(ctx);   // cierra sesión o cambia de paciente mientras se leía
        DatosWidget.guardar(ctx, epocaVieja, datos(null));
        DatosWidget.guardarFallo(ctx, epocaVieja, EstadoWidget.Lectura.SIN_CONEXION);

        assertNull(DatosWidget.leer(ctx));
        assertEquals(EstadoWidget.Lectura.NINGUNA, DatosWidget.lectura(ctx));
    }

    @Test
    public void sinConexionConservaLosDatosYSinAccesoLosBorra() {
        int epoca = DatosWidget.epoca(ctx);
        DatosWidget.guardar(ctx, epoca, datos(null));
        DatosWidget.guardarFallo(ctx, epoca, EstadoWidget.Lectura.SIN_CONEXION);
        assertNotNull(DatosWidget.leer(ctx));

        DatosWidget.guardarFallo(ctx, epoca, EstadoWidget.Lectura.SIN_ACCESO);
        assertNull(DatosWidget.leer(ctx));
    }

    @Test
    public void cambiarUOlvidarPacienteBorraLosDatos() {
        String uidAntes = PacienteActivo.uidElegido(ctx);
        String nombreAntes = PacienteActivo.nombre(ctx);
        try {
            PacienteActivo.elegir(ctx, "ana", "Ana");
            DatosWidget.guardar(ctx, DatosWidget.epoca(ctx), datos("Ana"));
            PacienteActivo.elegir(ctx, "ana", "Ana");   // el mismo: no se pierde nada
            assertNotNull(DatosWidget.leer(ctx));

            PacienteActivo.elegir(ctx, "luis", "Luis");
            assertNull(DatosWidget.leer(ctx));

            DatosWidget.guardar(ctx, DatosWidget.epoca(ctx), datos("Ana"));
            PacienteActivo.olvidar(ctx);
            assertNull(DatosWidget.leer(ctx));
        } finally {
            if (uidAntes != null) PacienteActivo.elegir(ctx, uidAntes, nombreAntes);
        }
    }

    @Test
    public void pintaHoraMedicamentoYCajon() {
        View vista = pintar("cuid", EstadoWidget.Lectura.BIEN, "13:00");
        assertEquals("Próxima toma · Ana", texto(vista, R.id.widgetTitulo));
        assertEquals("14:00", texto(vista, R.id.widgetHora));
        assertEquals("Paracetamol + Ibuprofeno", texto(vista, R.id.widgetMedicamento));
        assertEquals("Cajón 2", texto(vista, R.id.widgetCajon));
        assertEquals(View.VISIBLE, vista.findViewById(R.id.widgetToma).getVisibility());
        assertEquals(View.VISIBLE, vista.findViewById(R.id.widgetPie).getVisibility());
        assertEquals(true, texto(vista, R.id.widgetPie).startsWith("Actualizado a las "));

        assertEquals("Toma pendiente · Ana",
                texto(pintar("cuid", EstadoWidget.Lectura.BIEN, "14:10"), R.id.widgetTitulo));
        assertEquals(true, texto(pintar("cuid", EstadoWidget.Lectura.SIN_CONEXION, "13:00"),
                R.id.widgetPie).startsWith("Sin conexión · Datos de las "));
    }

    @Test
    public void sinSesionNoQuedaNadaDelPaciente() {
        View vista = pintar(null, EstadoWidget.Lectura.BIEN, "13:00");
        assertEquals("Próxima toma", texto(vista, R.id.widgetTitulo));
        assertEquals(View.GONE, vista.findViewById(R.id.widgetToma).getVisibility());
        assertEquals("", texto(vista, R.id.widgetHora));
        assertEquals("", texto(vista, R.id.widgetMedicamento));
        assertEquals("", texto(vista, R.id.widgetCajon));
        assertEquals(ctx.getString(R.string.widget_sin_sesion), texto(vista, R.id.widgetMensaje));
        assertEquals(View.GONE, vista.findViewById(R.id.widgetPie).getVisibility());
    }

    private View pintar(String sesion, EstadoWidget.Lectura lectura, String hora) {
        EstadoWidget.Datos datos = datos("Ana Pérez");
        EstadoWidget estado = EstadoWidget.calcular(sesion, "ana", datos, lectura, HOY, hora, AHORA);
        View[] vista = new View[1];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                vista[0] = ProximaTomaWidget.vistas(ctx, estado, datos).apply(ctx, new FrameLayout(ctx)));
        return vista[0];
    }

    private static String texto(View vista, int id) {
        return ((TextView) vista.findViewById(id)).getText().toString();
    }
}
