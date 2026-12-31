package com.equipo5.pillsense;




import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;

/**
 * Un solo sitio con la dirección de la base de datos de PillSense 2.0.
 * Si cambias de proyecto de Firebase, solo hay que cambiar URL.
 */
public final class Bd {

    public static final String URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    private Bd() { }

    /** La base de datos entera. */
    public static FirebaseDatabase db() {
        return FirebaseDatabase.getInstance(URL);
    }

    /** Atajo: Bd.ref("usuarios") en lugar de FirebaseDatabase.getInstance(URL).getReference("usuarios"). */
    public static DatabaseReference ref(String ruta) {
        return db().getReference(ruta);
    }

    /** La raíz, para hacer updateChildren con varias rutas a la vez. */
    public static DatabaseReference raiz() {
        return db().getReference();
    }
}
