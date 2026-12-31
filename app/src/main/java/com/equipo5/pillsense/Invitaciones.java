package com.equipo5.pillsense;

//  crear y canjear invitaciones de familiar

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.ServerValue;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class Invitaciones {

    public static final long VALIDEZ_MS = 7L * 24 * 60 * 60 * 1000;   // 7 días
    // Sin 0/O ni 1/I/L para que no se confundan al copiarlo a mano
    private static final String LETRAS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom AZAR = new SecureRandom();

    private Invitaciones() { }

    /** Código de 8 caracteres, p. ej. "K7MQ-2XPA" se guarda como "K7MQ2XPA". */
    public static String nuevoCodigo() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(LETRAS.charAt(AZAR.nextInt(LETRAS.length())));
        return sb.toString();
    }

    /** Lo que escribe la persona: quita espacios y guiones y pasa a mayúsculas. */
    public static String limpiar(String escrito) {
        return escrito == null ? "" : escrito.replace("-", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
    }

    /** Para enseñarlo bonito: "K7MQ2XPA" -> "K7MQ-2XPA". */
    public static String bonito(String codigo) {
        return codigo.length() == 8 ? codigo.substring(0, 4) + "-" + codigo.substring(4) : codigo;
    }

    /** El cuidador crea la invitación. */
    public static Task<Void> crear(String codigo, String pacienteUid, String nombrePaciente,
                                   FirebaseUser cuidador, String nombreCuidador, String correo) {
        Map<String, Object> inv = new HashMap<>();
        inv.put("pacienteUid", pacienteUid);
        inv.put("cuidadorUid", cuidador.getUid());
        inv.put("nombrePaciente", nombrePaciente != null ? nombrePaciente : "Paciente");
        inv.put("nombreCuidador", nombreCuidador != null ? nombreCuidador : "Cuidador");
        inv.put("correo", correo.trim().toLowerCase(Locale.ROOT));
        inv.put("creada", ServerValue.TIMESTAMP);
        // La caducidad se calcula con la hora del móvil; las reglas no dejan poner más de 8 días
        inv.put("expira", System.currentTimeMillis() + VALIDEZ_MS);
        inv.put("usado", false);
        return Bd.ref("invitaciones").child(codigo).setValue(inv);
    }

    /** Resultado de canjear: null = todo bien; si no, el texto del error para el usuario. */
    public interface AlTerminar { void listo(String error); }

    /**
     * El invitado (ya con sesión iniciada) usa el código.
     * En UN SOLO guardado: su ficha, el vínculo en el paciente y marcar el código como usado.
     */
    public static void canjear(String codigoEscrito, FirebaseUser yo, String miNombre, AlTerminar fin) {
        String codigo = limpiar(codigoEscrito);
        if (codigo.length() != 8) { fin.listo("El código tiene 8 letras y números"); return; }

        Bd.ref("invitaciones").child(codigo).get().addOnSuccessListener(inv -> {
            String error = comprobar(inv, yo);
            if (error != null) { fin.listo(error); return; }

            String pacienteUid = inv.child("pacienteUid").getValue(String.class);
            String nombrePaciente = inv.child("nombrePaciente").getValue(String.class);
            String nombre = (miNombre != null && !miNombre.trim().isEmpty()) ? miNombre.trim() : "Familiar";

            Map<String, Object> vinculo = new HashMap<>();
            vinculo.put("codigo", codigo);
            vinculo.put("nombre", nombre);

            Map<String, Object> cambios = new HashMap<>();
            cambios.put("usuarios/" + yo.getUid() + "/nombre", nombre);
            cambios.put("usuarios/" + yo.getUid() + "/rol", Roles.INVITADO);
            cambios.put("usuarios/" + yo.getUid() + "/correo", yo.getEmail());
            cambios.put("usuarios/" + yo.getUid() + "/pacientes/" + pacienteUid,
                    nombrePaciente != null ? nombrePaciente : "Paciente");
            cambios.put("usuarios/" + pacienteUid + "/invitados/" + yo.getUid(), vinculo);
            cambios.put("invitaciones/" + codigo + "/usado", true);
            cambios.put("invitaciones/" + codigo + "/usadoPor", yo.getUid());

            Bd.raiz().updateChildren(cambios)
                    .addOnSuccessListener(x -> fin.listo(null))
                    .addOnFailureListener(e -> fin.listo("No se ha podido usar la invitación. "
                            + "Comprueba que entras con el correo al que te invitaron."));
        }).addOnFailureListener(e -> fin.listo("Sin conexión. Inténtalo otra vez."));
    }

    /** Las mismas comprobaciones que hacen las reglas, para dar un mensaje claro. */
    private static String comprobar(DataSnapshot inv, FirebaseUser yo) {
        if (!inv.exists()) return "Ese código de invitación no existe";
        if (Boolean.TRUE.equals(inv.child("usado").getValue(Boolean.class))) return "Esa invitación ya se ha usado";
        Long expira = inv.child("expira").getValue(Long.class);
        if (expira == null || expira < System.currentTimeMillis()) return "La invitación ha caducado. Pide otra.";
        String correo = inv.child("correo").getValue(String.class);
        String miCorreo = yo.getEmail() != null ? yo.getEmail().toLowerCase(Locale.ROOT) : "";
        if (correo == null || !correo.equals(miCorreo)) {
            return "La invitación es para otro correo (" + correo + "). Regístrate con ese correo.";
        }
        return null;
    }

    /** Si la invitación no vale, se borra la cuenta recién creada para no dejarla a medias. */
    public static Task<Void> borrarCuentaNueva(FirebaseUser usuario) {
        return usuario != null ? usuario.delete() : Tasks.forResult(null);
    }
}
