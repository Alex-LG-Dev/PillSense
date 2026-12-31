package com.example.pasarela;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.Transaction;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.SendResponse;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.io.FileInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.ScheduledExecutorService;

// Pasarela de PillSense que corre en la Raspberry.
// 1) Cuando la base avisa por MQTT de que se abre un cajón, marca la toma como tomada en Firebase.
// 2) Cada minuto mira si alguna toma ha pasado su hora límite y avisa al avisador (T069).
// 3) Cuando cambian las tomas en la App, manda los horarios a la base por MQTT (T066).
// 4) Avisa de las tomas olvidadas al móvil de los cuidadores con FCM (T071).
// 5) Guarda cada aviso en avisos/{uid} para el historial de la App (T091).
// 6) Vigila si el pastillero está conectado (MQTT Last Will) y avisa a los cuidadores (T097).
// 7) Modo relleno (T105): mientras el cuidador rellena, abrir un cajón no es una toma ni da avisos;
//    al salir (a mano o a los 10 min) el pastillero pesa los cajones y se guarda el stock nuevo.
public class Pasarela {

    private static final String BROKER = "tcp://localhost:1883";
    private static final String TEMA = "pillsense/+/cajon/+";
    // T091: cualquier aviso nuevo del pastillero llega como pillsense/{uid}/evento/{tipo}
    private static final String TEMA_EVENTOS = "pillsense/+/evento/+";
    // T105: pesos de los cajones al salir del modo relleno (ver PesajeRelleno)
    private static final String TEMA_PESOS = "pillsense/+/pesos";
    private static final String CLAVE = "clave-firebase.json";      // tiene que estar al lado del .jar
    private static final String DB_URL =
            "https://pillsense-d14cb-default-rtdb.europe-west1.firebasedatabase.app/";

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    // Hora de España: así la fecha y la hora salen bien aunque la Raspberry tenga otra zona horaria
    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");

    private static DatabaseReference bd;
    private static MqttClient mqtt;

    // Guardo las tomas que ya he avisado para no repetir el aviso cada minuto
    private static final Set<String> avisadas = new HashSet<>();
    // Si reinicio la Raspberry, así no avisa de tomas olvidadas de hace horas
    private static final int MARGEN_MINUTOS = 60;
    // Último día con el que se mandaron los horarios al pastillero
    private static volatile LocalDate ultimoDiaEnviado = null;

    // ---------- T095: vinculación del pastillero ----------
    // ID fijo de este pastillero (más adelante será la MAC del ESP32)
    // Para pruebas se puede usar otro: java -Dpastillero.id=pastillero_t097 -jar pasarela.jar
    private static final String PASTILLERO_ID = System.getProperty("pastillero.id", "pastillero_prueba");
    // Solo para pruebas (-Dpasarela.soloVinculado=true): trabaja únicamente con el paciente
    // vinculado, para no mandar avisos ni escribir datos de los demás. Por defecto, todos.
    private static final boolean SOLO_VINCULADO = Boolean.getBoolean("pasarela.soloVinculado");

    /** true si, en modo prueba, este paciente no es el vinculado (o aún no hay ninguno). */
    private static boolean fueraDePrueba(String uid) {
        return SOLO_VINCULADO && (uidVinculado == null || !uidVinculado.equals(uid));
    }
    // Aquí se guarda el uid del paciente vinculado, para no vincular cada vez que arranca
    private static final String ARCHIVO_VINCULO = "vinculo.txt";
    private static final int MINUTOS_VALIDEZ = 5;
    // uid del paciente vinculado (null = todavía sin vincular)
    private static volatile String uidVinculado = null;
    // Mientras se espera a que lo vinculen
    private static final SecureRandom AZAR = new SecureRandom();
    private static String codigoActual = null;
    private static ValueEventListener escuchadorVinculo;
    private static ScheduledExecutorService relojCodigo;

    // ---------- T097: estado de conexión del pastillero ----------
    // El M5Stack publica aquí (retenido) "conectado" al conectarse y "durmiendo:SEGUNDOS" antes de
    // un reposo programado (T080). Su Last Will, también retenido, es "desconectado": Mosquitto lo
    // publica solo si la conexión se corta sin DISCONNECT (keepalive de 30 s -> como mucho ~45 s).
    // Va con el ID del pastillero y no con el uid: el M5Stack lo conoce aunque aún no esté vinculado.
    private static final String TEMA_ESTADO = "pillsense/" + PASTILLERO_ID + "/estado";
    private static final String CONECTADO = "conectado";
    private static final String DESCONECTADO = "desconectado";
    private static final String DURMIENDO = "durmiendo";
    private static final String SIN_CONEXION = "sin_conexion";   // mismo tipo que Aviso.SIN_CONEXION de la App
    // Si el M5Stack no se ha vuelto a conectar 60 s después de la hora a la que tenía que despertar, es un corte
    private static final long MARGEN_SUENO_MS = 60_000;
    // Si el M5Stack no dice cuánto va a dormir, se supone este máximo
    private static final long SUENO_POR_DEFECTO_S = 15 * 60;
    private static final long SUENO_MAXIMO_S = 24 * 60 * 60;
    private static final Object candadoEstado = new Object();
    // Último texto recibido en TEMA_ESTADO, para aplicarlo cuando se vincule un paciente
    private static String ultimoMensajeEstado = null;
    // Estado conocido y de qué paciente es (se recupera de Firebase al arrancar)
    private static String uidEstado = null;
    private static String estadoActual = null;
    private static long durmiendoHasta = 0;
    // Corte que todavía hay que avisar y tokens que ya tienen el aviso (no se repite el mismo corte)
    private static String corteActual = null;
    private static Set<String> tokensAvisadosCorte = ConcurrentHashMap.newKeySet();

    public static void main(String[] args) throws Exception {
        // Con locale turco "HIGH".toLowerCase() da "hıgh" y FCM rechaza la prioridad
        Locale.setDefault(Locale.ROOT);
        conectarFirebase();
        cargarEstadoGuardado();   // T097: antes de MQTT, para comparar con el mensaje retenido
        conectarMqtt();
        comprobarVinculo();   // T095
        escucharHorarios();
        escucharFotos();
        escucharOrdenes();    //posponer/silenciar desde la App
        escucharRelleno();    // T105
        Executors.newSingleThreadScheduledExecutor()
                .scheduleAtFixedRate(Pasarela::revisarOlvidadas, 10, 60, TimeUnit.SECONDS);
        // Cada minuto mira si ha cambiado el día para mandar los horarios con la fecha nueva
        Executors.newSingleThreadScheduledExecutor()
                .scheduleAtFixedRate(Pasarela::reenviarSiCambiaElDia, 60, 60, TimeUnit.SECONDS);
        // T097: cada 30 s revisa los reposos vencidos, reintenta avisos y confirma que la pasarela sigue viva
        Executors.newSingleThreadScheduledExecutor()
                .scheduleAtFixedRate(Pasarela::vigilarConexion, 30, 30, TimeUnit.SECONDS);
        // T105: cada segundo mira si el modo relleno ha llegado a los 10 minutos
        Executors.newSingleThreadScheduledExecutor()
                .scheduleAtFixedRate(Pasarela::revisarRelleno, 1, 1, TimeUnit.SECONDS);
        System.out.println("Pasarela en marcha. Escuchando " + TEMA + " (Ctrl+C para salir)");
        Thread.currentThread().join();   // para que el programa no se cierre
    }

    // ---------- T095: vinculación del pastillero ----------

    /** Al arrancar: si ya hay un paciente guardado, lo usa; si no, empieza la vinculación. */
    private static void comprobarVinculo() throws Exception {
        uidVinculado = leerVinculo();
        if (uidVinculado != null) {
            System.out.println("Pastillero " + PASTILLERO_ID + " vinculado a " + uidVinculado);
            aplicarEstadoPendiente(true);   // T097: por si el retenido llegó antes de leer vinculo.txt
        } else {
            System.out.println("Pastillero " + PASTILLERO_ID + " sin vincular");
            empezarVinculacion();
        }
    }

    /**
     * Genera un código, lo muestra y se queda escuchando vinculosPastillero/{id}/uid
     * hasta que la App lo rellene. Si el código caduca, genera otro.
     */
    private static void empezarVinculacion() throws Exception {
        DatabaseReference refVinculo = bd.child("vinculosPastillero").child(PASTILLERO_ID);
        // Por si quedaba un vínculo viejo (espero a que se borre antes de escuchar)
        refVinculo.removeValueAsync().get(10, TimeUnit.SECONDS);

        generarCodigo();

        // Salta cada vez que cambia el uid; cuando la App lo escribe, ya está vinculado
        escuchadorVinculo = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot datos) {
                String uid = datos.getValue(String.class);
                if (uid != null) vinculado(uid);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error escuchando el vínculo: " + error.getMessage());
            }
        };
        refVinculo.child("uid").addValueEventListener(escuchadorVinculo);

        // Cuando caduca el código, se borra y se genera otro
        relojCodigo = Executors.newSingleThreadScheduledExecutor();
        relojCodigo.scheduleAtFixedRate(() -> {
            if (uidVinculado != null) return;
            System.out.println("Código caducado, genero otro");
            borrarCodigo();
            generarCodigo();
        }, MINUTOS_VALIDEZ, MINUTOS_VALIDEZ, TimeUnit.MINUTES);
    }

    /** Crea un código de 6 números, lo sube a codigosPastillero y lo manda a la pantalla. */
    private static synchronized void generarCodigo() {
        String codigo = String.format(Locale.ROOT, "%06d", AZAR.nextInt(1_000_000));
        long expira = System.currentTimeMillis() + MINUTOS_VALIDEZ * 60_000L;

        Map<String, Object> datos = new HashMap<>();
        datos.put("pastilleroId", PASTILLERO_ID);
        datos.put("expira", expira);
        bd.child("codigosPastillero").child(codigo).setValueAsync(datos);

        codigoActual = codigo;
        publicarCodigo(codigo);
        System.out.println("Código de vinculación: " + codigo + " (caduca en " + MINUTOS_VALIDEZ + " min)");
    }

    /** La App ha escrito el uid: se guarda y se deja de esperar. */
    private static synchronized void vinculado(String uid) {
        if (uidVinculado != null) return;   // por si salta dos veces
        uidVinculado = uid;
        guardarVinculo(uid);
        borrarCodigo();
        publicarCodigo("");   // vacío = la pantalla deja de mostrar el código
        if (relojCodigo != null) relojCodigo.shutdown();
        bd.child("vinculosPastillero").child(PASTILLERO_ID).child("uid")
                .removeEventListener(escuchadorVinculo);
        System.out.println("Pastillero " + PASTILLERO_ID + " vinculado a " + uid);
        // T097: el paciente nuevo ve ya el estado actual, pero sin avisar de cortes de antes de vincularlo
        aplicarEstadoPendiente(false);
        // T105: el modo relleno leído antes de vincular era de otro paciente; se mira otra vez con este
        if (modoLeido.isDone()) aplicarRelleno(relleno.desdeFirebase(ultimoNodoRelleno, uid, ahoraServidor()));
    }

    private static synchronized void borrarCodigo() {
        if (codigoActual == null) return;
        bd.child("codigosPastillero").child(codigoActual).removeValueAsync();
        codigoActual = null;
    }

    /**
     * Manda el código por MQTT a pillsense/{PASTILLERO_ID}/codigo para que la M5Stack lo muestre.
     * Retenido: si la M5Stack se conecta más tarde, Mosquitto se lo da igualmente.
     */
    private static void publicarCodigo(String codigo) {
        try {
            MqttMessage mensaje = new MqttMessage(codigo.getBytes(StandardCharsets.UTF_8));
            mensaje.setRetained(true);
            mensaje.setQos(1);
            mqtt.publish("pillsense/" + PASTILLERO_ID + "/codigo", mensaje);
        } catch (Exception e) {
            System.out.println("No se pudo enviar el código por MQTT: " + e.getMessage());
        }
    }

    /** Lee el uid guardado en vinculo.txt, o null si no existe. */
    private static String leerVinculo() {
        Path ruta = Paths.get(ARCHIVO_VINCULO);
        if (!Files.exists(ruta)) return null;
        try {
            String uid = new String(Files.readAllBytes(ruta), StandardCharsets.UTF_8).trim();
            return uid.isEmpty() ? null : uid;
        } catch (Exception e) {
            System.out.println("No se pudo leer " + ARCHIVO_VINCULO + ": " + e.getMessage());
            return null;
        }
    }

    /** Guarda el uid del paciente en vinculo.txt. */
    private static void guardarVinculo(String uid) {
        try {
            Files.write(Paths.get(ARCHIVO_VINCULO), uid.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            System.out.println("No se pudo guardar " + ARCHIVO_VINCULO + ": " + e.getMessage());
        }
    }

    private static void conectarFirebase() throws Exception {
        // T106: la pasarela entra con su propio uid y cumple las reglas de seguridad
        // (antes entraba como admin y se las saltaba todas)
        Map<String, Object> identidad = new HashMap<>();
        identidad.put("uid", "pasarela-pillsense");

        FirebaseOptions opciones = FirebaseOptions.builder()
                .setCredentials(GoogleCredentials.fromStream(new FileInputStream(CLAVE)))
                .setDatabaseUrl(DB_URL)
                .setDatabaseAuthVariableOverride(identidad)
                .build();
        FirebaseApp.initializeApp(opciones);
        bd = FirebaseDatabase.getInstance().getReference();
        System.out.println("Conectado a Firebase");
    }

    private static void conectarMqtt() throws Exception {
        MqttClient cliente = new MqttClient(BROKER, "pasarela-raspberry", new MemoryPersistence());
        mqtt = cliente;
        MqttConnectOptions opciones = new MqttConnectOptions();
        opciones.setAutomaticReconnect(true);
        opciones.setCleanSession(true);

        cliente.setCallback(new MqttCallbackExtended() {
            @Override
            public void connectComplete(boolean reconexion, String broker) {
                try {
                    // si se reconecta hay que suscribirse otra vez
                    cliente.subscribe(new String[]{TEMA, TEMA_EVENTOS, TEMA_ESTADO, TEMA_PESOS},
                            new int[]{1, 1, 1, 1});
                    // T082: mientras estaba desconectada se ha podido perder algún "cerrado"
                    if (reconexion) tapas.olvidarTodas();
                    // T105: por si Mosquitto se ha reiniciado y ha perdido el estado retenido
                    publicarRelleno();
                    System.out.println("Conectado a Mosquitto");
                } catch (Exception e) {
                    System.out.println("No se pudo suscribir: " + e.getMessage());
                }
            }

            @Override
            public void connectionLost(Throwable causa) {
                System.out.println("Se perdió la conexión con Mosquitto, reintentando...");
            }

            @Override
            public void messageArrived(String tema, MqttMessage mensaje) {
                String[] partesTema = tema.split("/");
                if (partesTema.length == 3 && "pesos".equals(partesTema[2])) {
                    procesarPesos(partesTema[1], new String(mensaje.getPayload(), StandardCharsets.UTF_8).trim(),
                            mensaje.isRetained());   // T105
                    return;
                }
                if (TEMA_ESTADO.equals(tema)) {
                    procesarEstado(new String(mensaje.getPayload(), StandardCharsets.UTF_8).trim(),
                            mensaje.isRetained());   // T097
                    return;
                }
                procesar(tema, new String(mensaje.getPayload(), StandardCharsets.UTF_8).trim(),
                        mensaje.isRetained());
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) { }
        });

        cliente.connect(opciones);
    }

    // El tema llega como pillsense/{uid}/cajon/{n}
    private static void procesar(String tema, String texto, boolean retenido) {
        System.out.println("Recibido " + tema + " -> " + texto);
        String[] partes = tema.split("/");
        if (partes.length != 4) return;

        String uid = partes[1];
        // T106: este pastillero solo puede marcar tomas de SU paciente
        if (uidVinculado == null || !uidVinculado.equals(uid)) {
            System.out.println("Ignorado: " + uid + " no es el paciente de este pastillero");
            return;
        }

        if ("evento".equals(partes[2])) {
            String tipo = partes[3];
            // T105: los avisos que se paran al rellenar esperan a saber si se está rellenando
            if (!ModoRelleno.AVISOS_PARADOS.contains(tipo)) {
                guardarAviso(uid, tipo, texto, ServerValue.TIMESTAMP, null);
                return;
            }
            segunModoRelleno("el aviso " + tipo, () -> {
                if (relleno.paraAviso(tipo)) {
                    System.out.println("Aviso " + tipo + " no guardado: modo relleno (fase "
                            + relleno.fase() + ")");
                    return;
                }
                guardarAviso(uid, tipo, texto, ServerValue.TIMESTAMP, null);
            });
            return;
        }
        boolean abierto = "abierto".equalsIgnoreCase(texto);
        boolean cerrado = "cerrado".equalsIgnoreCase(texto);
        if (!abierto && !cerrado) return;
        // T082: un mensaje retenido es de antes (Mosquitto lo guardaba), no un cambio de ahora
        if (retenido) {
            System.out.println("Ignorado: mensaje retenido en " + tema);
            return;
        }
        int cajon;
        try {
            cajon = Integer.parseInt(partes[3]);
        } catch (NumberFormatException e) {
            System.out.println("Número de cajón no válido: " + partes[3]);
            return;
        }
        String clave = uid + "/" + cajon;
        // "cerrado" nunca crea un registro: solo deja lista la tapa para la siguiente apertura
        if (cerrado) {
            tapas.cerrar(clave);
            return;
        }
        if (!tapas.abrir(clave)) {
            System.out.println("Ignorado: el cajón " + cajon + " ya estaba abierto (mensaje repetido)");
            return;
        }
        // T105: la tapa se sigue de todas formas (EstadoTapas), así una tapa abierta para
        // rellenar que sigue abierta al salir del modo no cuenta como toma nueva
        segunModoRelleno("la apertura del cajón " + cajon, () -> {
            if (!relleno.registraTomas()) {
                System.out.println("Cajón " + cajon + " abierto en modo relleno: no es una toma");
                return;
            }
            marcarTomada(uid, cajon);
        });
    }

    // ---------- T082: registrar la toma al abrir la tapa ----------

    // Estado de las tapas, para que un "abierto" repetido no marque otra toma (ver EstadoTapas)
    private static final EstadoTapas tapas = new EstadoTapas();

    /**
     * Marca como tomadas las pastillas de ese cajón y de la misma hora que están ahora en su
     * franja (de su hora a su hora límite). Las reglas están en SeleccionToma. Cada una se
     * escribe en registros/{uid}/{fecha}/{idToma} con su id real y la fecha y hora de España.
     */
    private static void marcarTomada(String uid, int cajon) {
        ZonedDateTime momento = ZonedDateTime.now(ZONA);   // fecha y hora del mismo instante
        String hoy = momento.toLocalDate().format(FECHA);
        LocalTime ahora = momento.toLocalTime();

        bd.child("tomas").child(uid).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot tomas) {
                bd.child("registros").child(uid).child(hoy)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(DataSnapshot registros) {
                                List<SeleccionToma.Candidata> candidatas = new ArrayList<>();
                                for (DataSnapshot toma : tomas.getChildren()) {
                                    candidatas.add(new SeleccionToma.Candidata(
                                            toma.getKey(),
                                            toma.child("cajon").getValue(Integer.class),
                                            toma.child("hora").getValue(String.class),
                                            toma.child("horaLimite").getValue(String.class),
                                            registros.child(toma.getKey()).child("estado").getValue(String.class)));
                                }

                                List<String> ids = SeleccionToma.elegir(candidatas, cajon, ahora);
                                if (ids.isEmpty()) {
                                    System.out.println("Cajón " + cajon + " abierto, pero ninguna toma suya está en su hora ("
                                            + ahora.format(HORA) + "): no se marca nada");
                                    return;
                                }
                                System.out.println("Cajón " + cajon + " abierto: toma de las "
                                        + tomas.child(ids.get(0)).child("hora").getValue(String.class) + " -> " + ids);
                                for (String idToma : ids) {
                                    guardarTomada(uid, hoy, ahora.format(HORA), tomas.child(idToma));
                                }
                            }

                            @Override
                            public void onCancelled(DatabaseError error) {
                                System.out.println("Error leyendo registros: " + error.getMessage());
                            }
                        });
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error leyendo tomas: " + error.getMessage());
            }
        });
    }

    /**
     * Guarda el registro con una transacción: si mientras tanto se ha marcado desde la App
     * (o ya era "tomada" u "olvidada"), no se toca y se conserva su horaReal.
     * Lleva los mismos datos que guarda la App, para que el Historial la pueda reconstruir.
     */
    private static void guardarTomada(String uid, String hoy, String horaReal, DataSnapshot toma) {
        String idToma = toma.getKey();
        bd.child("registros").child(uid).child(hoy).child(idToma).runTransaction(new Transaction.Handler() {
            @Override
            public Transaction.Result doTransaction(MutableData registro) {
                if (SeleccionToma.registroCerrado(registro.child("estado").getValue(String.class))) {
                    return Transaction.abort();
                }
                registro.child("estado").setValue(SeleccionToma.TOMADA);
                registro.child("horaReal").setValue(horaReal);
                registro.child("origen").setValue("pastillero");   // para distinguirlo de cuando se marca desde la App
                registro.child("nombreMedicamento").setValue(toma.child("nombreMedicamento").getValue(String.class));
                registro.child("hora").setValue(toma.child("hora").getValue(String.class));
                registro.child("horaLimite").setValue(toma.child("horaLimite").getValue(String.class));
                registro.child("cajon").setValue(toma.child("cajon").getValue(Integer.class));
                return Transaction.success(registro);
            }

            @Override
            public void onComplete(DatabaseError error, boolean guardado, DataSnapshot datos) {
                if (error != null) {
                    System.out.println("Error al guardar la toma " + idToma + ": " + error.getMessage());
                } else if (guardado) {
                    System.out.println("Toma " + idToma + " (" + hoy + ") marcada como tomada a las " + horaReal);
                } else {
                    System.out.println("La toma " + idToma + " ya tenía registro: no se cambia");
                }
            }
        });
    }
    // T069. No escribo nada en Firebase porque la App ya la muestra como olvidada
    private static void revisarOlvidadas() {
        String hoy = LocalDate.now(ZONA).format(FECHA);
        LocalTime ahora = LocalTime.now(ZONA);

        bd.child("tomas").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot todas) {
                for (DataSnapshot paciente : todas.getChildren()) {
                    String uid = paciente.getKey();
                    if (fueraDePrueba(uid)) continue;
                    bd.child("registros").child(uid).child(hoy)
                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                @Override
                                public void onDataChange(DataSnapshot registros) {
                                    for (DataSnapshot toma : paciente.getChildren()) {
                                        String limite = toma.child("horaLimite").getValue(String.class);
                                        if (limite == null) continue;

                                        LocalTime horaLimite;
                                        try {
                                            horaLimite = LocalTime.parse(limite);
                                        } catch (Exception e) {
                                            continue;
                                        }
                                        if (!ahora.isAfter(horaLimite)) continue;
                                        if (java.time.Duration.between(horaLimite, ahora).toMinutes() > MARGEN_MINUTOS) continue;

                                        String estado = registros.child(toma.getKey()).child("estado").getValue(String.class);
                                        if ("tomada".equals(estado)) continue;

                                        String clave = hoy + "/" + uid + "/" + toma.getKey();
                                        String nombre = toma.child("nombreMedicamento").getValue(String.class);
                                        String horaToma = toma.child("hora").getValue(String.class);

                                        // T071: aviso al móvil de los cuidadores. Se intenta cada minuto
                                        // dentro del margen; solo se envía a los móviles que aún no lo tienen.
                                        avisarCuidadores(clave, uid, toma.getKey(), nombre, horaToma, hoy);

                                        boolean nueva;
                                        synchronized (avisadas) {
                                            nueva = avisadas.add(clave);
                                        }
                                        if (!nueva) continue;

                                        Integer cajon = toma.child("cajon").getValue(Integer.class);
                                        String texto = "Toma olvidada: " + (nombre != null ? nombre : "")
                                                + " (cajon " + cajon + ", " + horaToma + ")";
                                        avisar(uid, texto);

                                        // T091: la clave es fecha_idToma y la hora es la hora límite, así si
                                        // la Raspberry se reinicia se sobrescribe el mismo aviso y no sale repetido
                                        long momento = LocalDateTime.of(LocalDate.now(ZONA), horaLimite)
                                                .atZone(ZONA).toInstant().toEpochMilli();
                                        String textoApp = (nombre != null ? nombre : "Toma") + " de las " + horaToma
                                                + ". El cajón " + cajon + " sigue cerrado.";
                                        guardarAviso(uid, "toma_olvidada", textoApp, momento, hoy + "_" + toma.getKey());
                                    }
                                }

                                @Override
                                public void onCancelled(DatabaseError error) {
                                    System.out.println("Error leyendo registros: " + error.getMessage());
                                }
                            });
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error leyendo tomas: " + error.getMessage());
            }
        });
    }

    // ---------- T071: notificación FCM de toma olvidada a los cuidadores ----------

    // Las lecturas y envíos son bloqueantes: no se hacen en el hilo de eventos de Firebase
    private static final ExecutorService envios = Executors.newSingleThreadExecutor();
    // Tomas que se están enviando ahora mismo, para no lanzar el mismo envío dos veces
    private static final Set<String> enCurso = new HashSet<>();

    private static void avisarCuidadores(String clave, String uidPaciente, String idToma,
                                         String medicamento, String hora, String fecha) {
        synchronized (enCurso) {
            if (!enCurso.add(clave)) return;
        }
        envios.submit(() -> {
            try {
                enviarACuidadores(uidPaciente, idToma, medicamento, hora, fecha);
            } catch (Exception e) {
                System.out.println("FCM: error con la toma " + clave + ", se reintenta: " + e.getMessage());
            } finally {
                synchronized (enCurso) {
                    enCurso.remove(clave);
                }
            }
        });
    }

    /**
     * Manda el aviso solo a los móviles (usuarios/{cuidador}/fcmTokens) de los cuidadores
     * vinculados al paciente (usuarios/{paciente}/cuidadores).
     * Los envíos correctos se guardan en avisosOlvidadas/{paciente}/{fecha}/{idToma}/{token}
     * y no se repiten; los fallidos se vuelven a intentar en la siguiente revisión.
     */
    private static void enviarACuidadores(String uidPaciente, String idToma, String medicamento,
                                          String hora, String fecha) throws Exception {
        DataSnapshot paciente = leer(bd.child("usuarios").child(uidPaciente));
        List<String> destinatarios = destinatarios(paciente);   // T125: cuidadores + familiares
        if (destinatarios.isEmpty()) return;

        String rutaEnviados = "avisosOlvidadas/" + uidPaciente + "/" + fecha + "/" + idToma;
        DataSnapshot yaEnviados = leer(bd.child(rutaEnviados));
        String nombrePaciente = texto(paciente.child("nombre").getValue(String.class));

        for (String uidCuidador : destinatarios) {
            List<String> pendientes = new ArrayList<>();
            for (DataSnapshot token : leer(bd.child("usuarios").child(uidCuidador).child("fcmTokens")).getChildren()) {
                if (!yaEnviados.hasChild(token.getKey())) pendientes.add(token.getKey());
            }
            if (pendientes.isEmpty()) continue;

            // Solo datos y prioridad alta: la App construye la notificación aunque esté cerrada
            MulticastMessage mensaje = MulticastMessage.builder()
                    .addAllTokens(pendientes)
                    .putData("tipo", "toma_olvidada")
                    .putData("uidPaciente", uidPaciente)
                    .putData("nombrePaciente", nombrePaciente)
                    .putData("idToma", idToma)
                    .putData("medicamento", medicamento != null ? medicamento : "")
                    .putData("hora", hora != null ? hora : "")
                    .putData("fecha", fecha)
                    .setAndroidConfig(AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH).build())
                    .build();
            BatchResponse respuesta = FirebaseMessaging.getInstance().sendEachForMulticast(mensaje);

            Map<String, Object> cambios = new HashMap<>();
            for (int i = 0; i < pendientes.size(); i++) {
                String token = pendientes.get(i);
                SendResponse r = respuesta.getResponses().get(i);
                if (r.isSuccessful()) {
                    cambios.put(rutaEnviados + "/" + token, ServerValue.TIMESTAMP);
                } else if (r.getException() != null
                        && r.getException().getMessagingErrorCode() == MessagingErrorCode.UNREGISTERED) {
                    cambios.put("usuarios/" + uidCuidador + "/fcmTokens/" + token, null);   // móvil que ya no existe
                } else {
                    System.out.println("FCM: fallo enviando a " + uidCuidador + ", se reintenta: "
                            + (r.getException() != null ? r.getException().getMessage() : "desconocido"));
                }
            }
            if (!cambios.isEmpty()) bd.updateChildrenAsync(cambios).get(10, TimeUnit.SECONDS);
            System.out.println("FCM: toma " + idToma + " de " + uidPaciente + " -> "
                    + respuesta.getSuccessCount() + "/" + pendientes.size() + " avisos a " + uidCuidador);
        }
    }
    /** T125: a quién se avisa: los cuidadores del paciente y sus familiares invitados. */
    private static List<String> destinatarios(DataSnapshot paciente) {
        List<String> uids = new ArrayList<>();
        for (DataSnapshot c : paciente.child("cuidadores").getChildren()) uids.add(c.getKey());
        for (DataSnapshot i : paciente.child("invitados").getChildren()) {
            if (!uids.contains(i.getKey())) uids.add(i.getKey());
        }
        return uids;
    }
    /** Lectura de una sola vez, esperando el resultado (como mucho 10 s). */
    private static DataSnapshot leer(DatabaseReference ref) throws Exception {
        CompletableFuture<DataSnapshot> resultado = new CompletableFuture<>();
        ref.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot datos) {
                resultado.complete(datos);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                resultado.completeExceptionally(error.toException());
            }
        });
        return resultado.get(10, TimeUnit.SECONDS);
    }

    // T091. Todos los avisos se guardan igual: avisos/{uid}/{id} = {tipo, texto, momento}.
    // Si no le paso clave uso push(), que genera un id nuevo ordenado por tiempo.
    private static void guardarAviso(String uid, String tipo, String texto, Object momento, String clave) {
        Map<String, Object> aviso = new HashMap<>();
        aviso.put("tipo", tipo);
        aviso.put("texto", texto);
        aviso.put("momento", momento);

        DatabaseReference avisos = bd.child("avisos").child(uid);
        DatabaseReference nodo = (clave != null) ? avisos.child(clave) : avisos.push();
        nodo.setValueAsync(aviso);
        System.out.println("Aviso guardado en Firebase (" + tipo + ") para " + uid);
    }

    // ---------- T097: estado de conexión del pastillero ----------

    // Un estado guardado más viejo que esto no sirve para comparar: la pasarela llevaba
    // tiempo parada y no sabemos qué pasó mientras (mejor no avisar de un corte antiguo)
    private static final long VALIDEZ_ESTADO_GUARDADO_MS = 3 * 60 * 1000;

    /**
     * pastilleros/{PASTILLERO_ID}/estado/{uidPaciente} = {uid, estado, momento, revisado, hasta}.
     * Uno por paciente: si se vincula otro, no ve el estado del anterior (lo comprueban las reglas).
     */
    private static DatabaseReference refEstado(String uid) {
        return bd.child("pastilleros").child(PASTILLERO_ID).child("estado").child(uid);
    }

    /**
     * Recupera el último estado guardado para no avisar dos veces del mismo corte si la pasarela
     * se reinicia. Solo sirve si es del paciente que está vinculado ahora y es reciente.
     */
    private static void cargarEstadoGuardado() {
        String uid = leerVinculo();
        if (uid == null) return;
        try {
            DataSnapshot guardado = leer(refEstado(uid));
            if (!uid.equals(guardado.child("uid").getValue(String.class))) return;
            Long revisado = guardado.child("revisado").getValue(Long.class);
            if (revisado == null || System.currentTimeMillis() - revisado > VALIDEZ_ESTADO_GUARDADO_MS) {
                System.out.println("Estado guardado del pastillero demasiado antiguo: no se usa");
                return;
            }
            Long hasta = guardado.child("hasta").getValue(Long.class);
            synchronized (candadoEstado) {
                uidEstado = uid;
                estadoActual = guardado.child("estado").getValue(String.class);
                durmiendoHasta = hasta != null ? hasta : 0;
            }
            System.out.println("Estado guardado del pastillero: " + estadoActual);
        } catch (Exception e) {
            System.out.println("No se pudo leer el estado guardado del pastillero: " + e.getMessage());
        }
    }

    /** Llega por MQTT. Retenido = Mosquitto lo guardaba de antes, no sabemos cuándo pasó. */
    private static void procesarEstado(String texto, boolean retenido) {
        System.out.println("Estado del pastillero" + (retenido ? " (retenido)" : "") + " -> " + texto);
        // T082: el pastillero se acaba de (re)conectar; si se perdió un "cerrado" mientras
        // estaba desconectado, su siguiente apertura tiene que contar
        if (!retenido && CONECTADO.equalsIgnoreCase(texto)) tapas.olvidarTodas();
        synchronized (candadoEstado) {
            ultimoMensajeEstado = texto;
            String uid = uidVinculado;
            if (uid == null) return;   // sin paciente: se aplicará al vincularlo
            aplicarEstado(uid, texto, !retenido, true);
        }
    }

    /** Aplica el último estado recibido al paciente recién vinculado (o leído de vinculo.txt). */
    private static void aplicarEstadoPendiente(boolean puedeAvisar) {
        synchronized (candadoEstado) {
            String uid = uidVinculado;
            if (uid != null && ultimoMensajeEstado != null) {
                aplicarEstado(uid, ultimoMensajeEstado, false, puedeAvisar);
            }
        }
    }

    // Siempre con candadoEstado cogido
    private static void aplicarEstado(String uid, String texto, boolean momentoConocido, boolean puedeAvisar) {
        String minusculas = texto.toLowerCase(Locale.ROOT);
        String nuevo;
        long hasta = 0;
        if (minusculas.equals(CONECTADO)) {
            nuevo = CONECTADO;
        } else if (minusculas.equals(DESCONECTADO)) {
            nuevo = DESCONECTADO;
        } else if (minusculas.startsWith(DURMIENDO)) {
            nuevo = DURMIENDO;
            hasta = System.currentTimeMillis() + segundosDeSueno(minusculas) * 1000;
        } else {
            System.out.println("Estado del pastillero no válido: " + texto);
            return;
        }

        // Estado de otro paciente (pastillero revinculado): no se compara con él
        if (!uid.equals(uidEstado)) {
            uidEstado = uid;
            estadoActual = null;
            durmiendoHasta = 0;
            corteActual = null;
        }
        // Reposo programado (T080): si el M5Stack se duerme sin DISCONNECT, su Last Will no es un corte
        if (DESCONECTADO.equals(nuevo) && DURMIENDO.equals(estadoActual)
                && System.currentTimeMillis() <= durmiendoHasta + MARGEN_SUENO_MS) {
            System.out.println("Desconexión durante el reposo programado: no es un corte");
            return;
        }
        // Mismo estado (p. ej. el retenido al reconectar la pasarela): nada nuevo, no se repite el aviso
        if (nuevo.equals(estadoActual)) return;
        cambiarEstado(uid, nuevo, hasta, momentoConocido, puedeAvisar);
    }

    // Siempre con candadoEstado cogido
    private static void cambiarEstado(String uid, String nuevo, long hasta,
                                      boolean momentoConocido, boolean puedeAvisar) {
        String anterior = estadoActual;
        estadoActual = nuevo;
        durmiendoHasta = hasta;

        Map<String, Object> estado = new HashMap<>();
        estado.put("uid", uid);
        estado.put("estado", nuevo);
        // Si no sabemos cuándo pasó (mensaje retenido), mejor no inventarlo
        if (momentoConocido) estado.put("momento", ServerValue.TIMESTAMP);
        estado.put("revisado", ServerValue.TIMESTAMP);
        if (hasta > 0) estado.put("hasta", hasta);
        refEstado(uid).setValueAsync(estado);
        System.out.println("Pastillero " + PASTILLERO_ID + ": " + anterior + " -> " + nuevo
                + " (" + LocalDateTime.now(ZONA).format(DateTimeFormatter.ISO_LOCAL_TIME) + ")");

        if (!DESCONECTADO.equals(nuevo)) {
            corteActual = null;   // se ha vuelto a conectar (o duerme): ya no hay corte que avisar
            return;
        }
        // Solo es un corte nuevo si antes estaba conectado o durmiendo
        if (puedeAvisar && (CONECTADO.equals(anterior) || DURMIENDO.equals(anterior))) {
            empezarCorte(uid, DURMIENDO.equals(anterior));
        }
    }

    /** "durmiendo:600" -> 600. Si no viene o no es válido, el máximo por defecto. */
    private static long segundosDeSueno(String texto) {
        try {
            long segundos = Long.parseLong(texto.substring(texto.indexOf(':') + 1).trim());
            if (segundos > 0 && segundos <= SUENO_MAXIMO_S) return segundos;
        } catch (NumberFormatException ignorada) { }
        System.out.println("Reposo sin duración válida, se suponen " + SUENO_POR_DEFECTO_S + " s");
        return SUENO_POR_DEFECTO_S;
    }

    // Siempre con candadoEstado cogido. Un corte = un aviso en el historial y una notificación por móvil.
    private static void empezarCorte(String uid, boolean noDesperto) {
        corteActual = uid + "-" + System.currentTimeMillis();
        tokensAvisadosCorte = ConcurrentHashMap.newKeySet();
        guardarAviso(uid, SIN_CONEXION, noDesperto
                ? "El pastillero no se ha vuelto a conectar después del reposo programado"
                : "El pastillero se ha quedado sin conexión", ServerValue.TIMESTAMP, null);
        lanzarAvisoCorte();
    }

    /** Cada 30 s: reposos vencidos, reintentos de FCM y "revisado" para que la App sepa que esto sigue vivo. */
    private static void vigilarConexion() {
        try {
            String uid = uidVinculado;
            // Sin Mosquitto no sabemos nada del pastillero: se deja de actualizar "revisado"
            if (uid == null || mqtt == null || !mqtt.isConnected()) return;
            synchronized (candadoEstado) {
                if (!uid.equals(uidEstado) || estadoActual == null) return;
                if (DURMIENDO.equals(estadoActual)
                        && System.currentTimeMillis() > durmiendoHasta + MARGEN_SUENO_MS) {
                    cambiarEstado(uid, DESCONECTADO, 0, true, true);   // no ha despertado
                } else {
                    refEstado(uid).child("revisado").setValueAsync(ServerValue.TIMESTAMP);
                }
                if (corteActual != null) lanzarAvisoCorte();   // reintenta los móviles que fallaron
            }
        } catch (Exception e) {
            // Si una excepción se escapa, el executor deja de llamar a este método
            System.out.println("Error vigilando la conexión: " + e.getMessage());
        }
    }

    // Siempre con candadoEstado cogido
    private static void lanzarAvisoCorte() {
        final String corte = corteActual;
        final String uid = uidEstado;
        final Set<String> enviados = tokensAvisadosCorte;
        if (corte == null || uid == null) return;
        synchronized (enCurso) {
            if (!enCurso.add(corte)) return;
        }
        envios.submit(() -> {
            try {
                if (enviarSinConexion(uid, corte, enviados)) {
                    synchronized (candadoEstado) {
                        if (corte.equals(corteActual)) corteActual = null;   // todos avisados
                    }
                }
            } catch (Exception e) {
                System.out.println("FCM: error avisando del corte " + corte + ", se reintenta: " + e.getMessage());
            } finally {
                synchronized (enCurso) {
                    enCurso.remove(corte);
                }
            }
        });
    }

    /**
     * Igual que enviarACuidadores pero para el corte de conexión. Los tokens ya avisados de este
     * corte no se repiten. Devuelve true si no queda ningún móvil por avisar.
     */
    private static boolean enviarSinConexion(String uidPaciente, String corte, Set<String> enviados)
            throws Exception {
        DataSnapshot paciente = leer(bd.child("usuarios").child(uidPaciente));
        String nombrePaciente = texto(paciente.child("nombre").getValue(String.class));
        boolean todos = true;
        for (String uidCuidador : destinatarios(paciente)) {   // T125: cuidadores + familiares
            List<String> pendientes = new ArrayList<>();
            for (DataSnapshot token : leer(bd.child("usuarios").child(uidCuidador).child("fcmTokens")).getChildren()) {
                if (!enviados.contains(token.getKey())) pendientes.add(token.getKey());
            }
            if (pendientes.isEmpty()) continue;

            MulticastMessage mensaje = MulticastMessage.builder()
                    .addAllTokens(pendientes)
                    .putData("tipo", SIN_CONEXION)
                    .putData("uidPaciente", uidPaciente)
                    .putData("nombrePaciente", nombrePaciente)
                    .putData("idAviso", corte)
                    .setAndroidConfig(AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH).build())
                    .build();
            BatchResponse respuesta = FirebaseMessaging.getInstance().sendEachForMulticast(mensaje);

            Map<String, Object> borrar = new HashMap<>();
            for (int i = 0; i < pendientes.size(); i++) {
                SendResponse r = respuesta.getResponses().get(i);
                if (r.isSuccessful()) {
                    enviados.add(pendientes.get(i));
                } else if (r.getException() != null
                        && r.getException().getMessagingErrorCode() == MessagingErrorCode.UNREGISTERED) {
                    borrar.put("usuarios/" + uidCuidador + "/fcmTokens/" + pendientes.get(i), null);
                } else {
                    todos = false;
                    System.out.println("FCM: fallo avisando del corte a " + uidCuidador + ", se reintenta: "
                            + (r.getException() != null ? r.getException().getMessage() : "desconocido"));
                }
            }
            if (!borrar.isEmpty()) bd.updateChildrenAsync(borrar).get(10, TimeUnit.SECONDS);
            System.out.println("FCM: sin conexión de " + uidPaciente + " -> " + respuesta.getSuccessCount()
                    + "/" + pendientes.size() + " avisos a " + uidCuidador + " ("
                    + LocalDateTime.now(ZONA).format(DateTimeFormatter.ISO_LOCAL_TIME) + ")");
        }
        return todos;
    }

    private static void avisar(String uid, String texto) {
        try {
            mqtt.publish("pillsense/" + uid + "/aviso", new MqttMessage(texto.getBytes()));
            System.out.println("Aviso enviado a " + uid + ": " + texto);
        } catch (Exception e) {
            System.out.println("No se pudo enviar el aviso: " + e.getMessage());
        }
    }
    // T077. Fotos de los medicamentos para la pantalla grande de la Raspberry.
    // Se mandan en un tema aparte (pillsense/{uid}/fotos) y no con los horarios,
    // porque el M5Stack solo tiene 1024 bytes de buffer y las fotos en Base64 ocupan mucho.
    // Formato: {"Ibuprofeno":"<jpeg en Base64>", ...} con el mismo nombre que llevan las tomas.
    private static void escucharFotos() {
        bd.child("medicamentos").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot todos) {
                for (DataSnapshot paciente : todos.getChildren()) {
                    if (fueraDePrueba(paciente.getKey())) continue;
                    StringBuilder fotos = new StringBuilder("{");
                    for (DataSnapshot med : paciente.getChildren()) {
                        String nombre = med.child("nombre").getValue(String.class);
                        String foto = med.child("imagenBase64").getValue(String.class);
                        if (nombre == null || foto == null || foto.isEmpty()) continue;
                        if (fotos.length() > 1) fotos.append(",");
                        fotos.append("\"").append(texto(nombre)).append("\":\"").append(texto(foto)).append("\"");
                    }
                    fotos.append("}");
                    publicarRetenido("pillsense/" + paciente.getKey() + "/fotos", fotos.toString());
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error leyendo medicamentos: " + error.getMessage());
            }
        });
    }

    private static void publicarRetenido(String tema, String texto) {
        try {
            MqttMessage mensaje = new MqttMessage(texto.getBytes("UTF-8"));
            mensaje.setRetained(true);
            mensaje.setQos(1);
            mqtt.publish(tema, mensaje);
            System.out.println("Fotos enviadas a " + tema + " (" + texto.length() + " caracteres)");
        } catch (Exception e) {
            System.out.println("No se pudo publicar en " + tema + ": " + e.getMessage());
        }
    }

    // T066. addValueEventListener se ejecuta al empezar y cada vez que cambian las tomas
    // Además de la hora, se manda la fecha de hoy para que el pastillero no tenga que
    // calcular el día con su propio reloj (eso hacía que las tomas salieran 1 o 2 días después).
    private static void escucharHorarios() {
        bd.child("tomas").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot todas) {
                enviarTodos(todas);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error escuchando horarios: " + error.getMessage());
            }
        });
    }

    // Si nadie cambia las tomas, el listener de arriba no vuelve a saltar y el pastillero
    // se quedaría con la fecha de ayer. Por eso, cuando cambia el día, se leen las tomas
    // otra vez y se mandan con la fecha nueva. Se llama cada minuto desde main.
    private static void reenviarSiCambiaElDia() {
        LocalDate hoy = LocalDate.now(ZONA);
        if (hoy.equals(ultimoDiaEnviado)) return;   // sigue siendo el mismo día, no hay nada que hacer
        bd.child("tomas").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot todas) {
                System.out.println("Ha cambiado el día, vuelvo a mandar los horarios");
                enviarTodos(todas);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error leyendo tomas: " + error.getMessage());
            }
        });
    }

    // Monta la lista de tomas de cada paciente y se la manda a su pastillero
    private static void enviarTodos(DataSnapshot todas) {
        // Fecha de hoy en hora de España.
        // El pastillero solo trabaja con las tomas de hoy, así que todas van con esta fecha.
        LocalDate dia = LocalDate.now(ZONA);
        String hoy = dia.format(FECHA);
        for (DataSnapshot paciente : todas.getChildren()) {
            if (fueraDePrueba(paciente.getKey())) continue;
            List<String[]> tomas = new ArrayList<>();   // guardo la hora para poder ordenarlas
            for (DataSnapshot toma : paciente.getChildren()) {
                String hora = toma.child("hora").getValue(String.class);
                if (hora == null) continue;
                Integer cajon = toma.child("cajon").getValue(Integer.class);
                // Cada toma lleva su fecha, p. ej.:
                // {"fecha":"2026-12-03","cajon":1,"hora":"14:00","limite":"14:30","medicamento":"..."}
                String json = "{\"fecha\":\"" + hoy + "\""
                        + ",\"cajon\":" + (cajon != null ? cajon : 0)
                        + ",\"hora\":\"" + hora + "\""
                        + ",\"limite\":\"" + texto(toma.child("horaLimite").getValue(String.class)) + "\""
                        + ",\"medicamento\":\"" + texto(toma.child("nombreMedicamento").getValue(String.class)) + "\"}";
                tomas.add(new String[]{hora, json});
            }
            tomas.sort((a, b) -> a[0].compareTo(b[0]));

            StringBuilder lista = new StringBuilder("[");
            for (int i = 0; i < tomas.size(); i++) {
                if (i > 0) lista.append(",");
                lista.append(tomas.get(i)[1]);
            }
            lista.append("]");
            enviarHorarios(paciente.getKey(), lista.toString());
        }
        ultimoDiaEnviado = dia;   // apunto el día para saber cuándo cambia
    }

    private static void enviarHorarios(String uid, String json) {
        try {
            MqttMessage mensaje = new MqttMessage(json.getBytes("UTF-8"));
            mensaje.setRetained(true);   // Mosquitto lo guarda y se lo da a la base aunque se conecte más tarde
            mensaje.setQos(1);
            mqtt.publish("pillsense/" + uid + "/horarios", mensaje);
            System.out.println("Horarios enviados a " + uid + ": " + json);
        } catch (Exception e) {
            System.out.println("No se pudieron enviar los horarios: " + e.getMessage());
        }
    }

    // ---------- Posponer/silenciar el aviso desde la App ----------
    // Si la orden tiene más de 1 minuto no se manda. Al arrancar, Firebase devuelve
    // la última orden guardada, y no queremos que el pastillero ejecute una orden vieja.
    private static final long MAX_EDAD_ORDEN_MS = 60_000;

    /** Escucha ordenesPastillero/{uid}: la App escribe ahí al pulsar Posponer o Ya me la he tomado. */
    private static void escucharOrdenes() {
        bd.child("ordenesPastillero").addChildEventListener(new ChildEventListener() {
            @Override
            public void onChildAdded(DataSnapshot datos, String anterior) {
                reenviarOrden(datos);   // primera orden de un paciente
            }

            @Override
            public void onChildChanged(DataSnapshot datos, String anterior) {
                reenviarOrden(datos);   // el paciente ha pulsado otra vez
            }

            @Override
            public void onChildRemoved(DataSnapshot datos) { }

            @Override
            public void onChildMoved(DataSnapshot datos, String anterior) { }

            @Override
            public void onCancelled(DatabaseError error) {
                System.out.println("Error escuchando órdenes: " + error.getMessage());
            }
        });
    }

    /** Manda la orden al M5Stack por pillsense */
    private static void reenviarOrden(DataSnapshot datos) {
        String uid = datos.getKey();
        if (fueraDePrueba(uid)) return;
        String orden = datos.child("orden").getValue(String.class);
        Integer cajon = datos.child("cajon").getValue(Integer.class);
        Long momento = datos.child("momento").getValue(Long.class);
        if (orden == null || cajon == null || momento == null) return;

        long edad = System.currentTimeMillis() - momento;
        if (edad > MAX_EDAD_ORDEN_MS) {
            System.out.println("Orden vieja de " + uid + " (" + orden + "), no se manda");
            return;
        }

        String json = "{\"orden\":\"" + orden + "\",\"cajon\":" + cajon + "}";
        try {
            MqttMessage mensaje = new MqttMessage(json.getBytes(StandardCharsets.UTF_8));
            mensaje.setRetained(false);   // sin retain: una orden vieja no se repite al reconectar el M5Stack
            mensaje.setQos(1);
            mqtt.publish("pillsense/" + uid + "/orden", mensaje);
            System.out.println("Orden enviada a " + uid + ": " + json);
        } catch (Exception e) {
            System.out.println("No se pudo enviar la orden: " + e.getMessage());
        }
    }
    // ---------- T105: modo relleno ----------
    // La App lo guarda en pastilleros/{PASTILLERO_ID}/modoRelleno =
    //   {activo, inicio (hora del servidor), uid (paciente), por (cuidador), fin?, motivoFin?, finPor?, pesaje?}
    // La pasarela se lo pasa al pastillero por MQTT (pillsense/{uid}/relleno, retenido), lo termina
    // a los 10 minutos y, al salir, guarda los pesos de los cajones en pastilleros/{PASTILLERO_ID}/stock.

    private static final ModoRelleno relleno = new ModoRelleno();
    // Se completa al leer modoRelleno por primera vez (antes no se sabe si se está rellenando)
    private static final CompletableFuture<Void> modoLeido = new CompletableFuture<>();
    private static volatile ModoRelleno.Nodo ultimoNodoRelleno = null;
    // Hora del servidor - hora de la Raspberry: el inicio lo pone el servidor (ServerValue.TIMESTAMP)
    private static volatile long desfaseServidor = 0;
    // Como mucho esto esperando a saber el modo antes de decidir una apertura o un aviso
    private static final long ESPERA_MODO_S = 15;
    // Las esperas y las escrituras bloqueantes del modo relleno, fuera de los hilos de MQTT y Firebase
    private static final ExecutorService tareasRelleno = Executors.newSingleThreadExecutor();
    private static final Object candadoRelleno = new Object();
    // Fin por tiempo que no se ha podido guardar en Firebase: se reintenta
    private static volatile Long finPorReintentar = null;
    private static volatile long ultimoIntentoFin = 0;
    private static final long REINTENTO_FIN_MS = 30_000;

    private static DatabaseReference refRelleno() {
        return bd.child("pastilleros").child(PASTILLERO_ID).child("modoRelleno");
    }

    private static long ahoraServidor() {
        return System.currentTimeMillis() + desfaseServidor;
    }

    /** Escucha modoRelleno y la hora del servidor. Firebase lo vuelve a mandar al reconectar. */
    private static void escucharRelleno() {
        FirebaseDatabase.getInstance().getReference(".info/serverTimeOffset")
                .addValueEventListener(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot datos) {
                        Object valor = datos.getValue();
                        desfaseServidor = valor instanceof Number ? ((Number) valor).longValue() : 0;
                    }

                    @Override
                    public void onCancelled(DatabaseError error) { }
                });

        refRelleno().addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot datos) {
                ModoRelleno.Nodo nodo = datos.exists() ? new ModoRelleno.Nodo(
                        datos.child("activo").getValue(Boolean.class),
                        datos.child("inicio").getValue(Long.class),
                        datos.child("uid").getValue(String.class),
                        datos.child("pesaje").child("sesion").getValue(Long.class)) : null;
                ultimoNodoRelleno = nodo;
                aplicarRelleno(relleno.desdeFirebase(nodo, uidVinculado, ahoraServidor()));
                modoLeido.complete(null);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                // Sin permiso (reglas sin desplegar) no se sabe nunca el modo: no se registran tomas
                System.out.println("ERROR: no se puede leer el modo relleno (" + error.getMessage()
                        + "). Mientras tanto no se registran aperturas ni avisos de cajón/peso.");
            }
        });
    }

    /**
     * Hace la tarea cuando ya se sabe si se está rellenando. Si todavía no se sabe (la pasarela
     * acaba de arrancar), espera un poco; si sigue sin saberse, no la hace: mejor no registrar
     * una toma o un aviso que registrarlo mal.
     */
    private static void segunModoRelleno(String que, Runnable tarea) {
        if (relleno.conocida()) {
            tarea.run();
            return;
        }
        System.out.println("Modo relleno aún sin leer: espero para decidir " + que);
        tareasRelleno.submit(() -> {
            try {
                modoLeido.get(ESPERA_MODO_S, TimeUnit.SECONDS);
            } catch (Exception ignorada) { }
            if (!relleno.conocida()) {
                System.out.println("No se sabe si está en modo relleno: no se registra " + que);
                return;
            }
            tarea.run();
        });
    }

    /** Lo que hay que hacer después de un cambio de ModoRelleno. */
    private static void aplicarRelleno(ModoRelleno.Cambio cambio) {
        switch (cambio.accion) {
            case NADA:
                return;
            case ACTIVAR:
                System.out.println("Modo relleno ACTIVADO (sesión " + cambio.sesion + ") hasta las "
                        + horaDe(cambio.sesion + ModoRelleno.DURACION_MS));
                break;
            case FINALIZAR:
                System.out.println("Modo relleno TERMINADO " + (cambio.escribirFin ? "a los 10 minutos" : "desde la App")
                        + " (sesión " + cambio.sesion + "): se pide pesar los cajones");
                if (cambio.escribirFin) escribirFinPorTiempo(cambio.sesion);
                break;
            case SIN_PESOS:
                System.out.println("Modo relleno: no han llegado pesos válidos de la sesión " + cambio.sesion
                        + ". El stock no se cambia.");
                guardarPesaje(cambio.sesion, 0);
                break;
            case PUBLICAR:
                System.out.println("Modo relleno: " + relleno.fase());
                break;
        }
        publicarRelleno();
    }

    /** Cada segundo: fin automático a los 10 minutos y reintento de guardarlo en Firebase. */
    private static void revisarRelleno() {
        try {
            aplicarRelleno(relleno.revisar(ahoraServidor()));
            Long pendiente = finPorReintentar;
            if (pendiente != null && System.currentTimeMillis() - ultimoIntentoFin > REINTENTO_FIN_MS) {
                finPorReintentar = null;
                escribirFinPorTiempo(pendiente);
            }
        } catch (Exception e) {
            // Si una excepción se escapa, el executor deja de llamar a este método
            System.out.println("Error revisando el modo relleno: " + e.getMessage());
        }
    }

    /**
     * Estado retenido en pillsense/{uid}/relleno (ver ModoRelleno.mensajeMqtt). Retenido para que
     * el pastillero lo sepa aunque se reinicie o se conecte más tarde. Con candado, para que dos
     * hilos no lo publiquen en desorden.
     */
    private static void publicarRelleno() {
        String uid = uidVinculado;
        if (uid == null || mqtt == null) return;
        synchronized (candadoRelleno) {
            String texto = relleno.mensajeMqtt();
            if (texto == null) return;   // aún no se sabe: se deja lo que hubiera
            try {
                MqttMessage mensaje = new MqttMessage(texto.getBytes(StandardCharsets.UTF_8));
                mensaje.setRetained(true);
                mensaje.setQos(1);
                mqtt.publish("pillsense/" + uid + "/relleno", mensaje);
                System.out.println("Modo relleno enviado a " + uid + ": " + texto);
            } catch (Exception e) {
                System.out.println("No se pudo enviar el modo relleno (se reenvía al reconectar): " + e.getMessage());
            }
        }
    }

    /**
     * Fin a los 10 minutos: solo si sigue activo el MISMO relleno (si el cuidador ya lo ha
     * terminado o ha empezado otro, no se toca). fin = inicio + 10 min, la hora exacta.
     */
    private static void escribirFinPorTiempo(long sesion) {
        ultimoIntentoFin = System.currentTimeMillis();
        refRelleno().runTransaction(new Transaction.Handler() {
            @Override
            public Transaction.Result doTransaction(MutableData nodo) {
                Long inicio = nodo.child("inicio").getValue(Long.class);
                if (!Boolean.TRUE.equals(nodo.child("activo").getValue(Boolean.class))
                        || inicio == null || inicio != sesion) {
                    return Transaction.abort();
                }
                nodo.child("activo").setValue(false);
                nodo.child("fin").setValue(sesion + ModoRelleno.DURACION_MS);
                nodo.child("motivoFin").setValue("tiempo");
                return Transaction.success(nodo);
            }

            @Override
            public void onComplete(DatabaseError error, boolean guardado, DataSnapshot datos) {
                if (error != null) {
                    System.out.println("No se pudo guardar el fin del modo relleno, se reintenta: " + error.getMessage());
                    finPorReintentar = sesion;
                } else if (guardado) {
                    System.out.println("Fin del modo relleno guardado en Firebase (10 minutos)");
                }
            }
        });
    }

    /** Llegan los pesos de los cajones (pillsense/{uid}/pesos). */
    private static void procesarPesos(String uid, String texto, boolean retenido) {
        System.out.println("Recibido pillsense/" + uid + "/pesos -> " + texto);
        if (uidVinculado == null || !uidVinculado.equals(uid)) {
            System.out.println("Ignorado: " + uid + " no es el paciente de este pastillero");
            return;
        }
        if (retenido) {
            System.out.println("Ignorados: pesos retenidos (son de antes)");
            return;
        }
        PesajeRelleno.Lectura lectura = PesajeRelleno.leer(texto);
        if (lectura.sesion == null) {
            System.out.println("Pesos con formato no válido: no se guarda nada");
            return;
        }
        if (!lectura.hayAlguno()) {
            System.out.println("Ningún peso válido: el stock no cambia (se sigue esperando)");
            return;
        }
        if (!relleno.tomarPesos(lectura.sesion)) {
            System.out.println("Pesos ignorados: no se esperaban (viejos, repetidos o de otro relleno)");
            return;
        }
        tareasRelleno.submit(() -> guardarStock(uid, lectura.sesion, lectura.validos));
    }

    /**
     * pastilleros/{PASTILLERO_ID}/stock/{cajon} = {peso, momento, uid, sesion}, solo los cajones
     * con un peso válido (los demás se quedan como estaban). Después se apunta el pesaje en
     * modoRelleno y vuelven los avisos de peso.
     */
    private static void guardarStock(String uid, long sesion, Map<Integer, Double> pesos) {
        Map<String, Object> cambios = new HashMap<>();
        for (Map.Entry<Integer, Double> peso : pesos.entrySet()) {
            Map<String, Object> stock = new HashMap<>();
            stock.put("peso", peso.getValue());
            stock.put("momento", ServerValue.TIMESTAMP);
            stock.put("uid", uid);
            stock.put("sesion", sesion);
            cambios.put("stock/" + peso.getKey(), stock);
        }
        try {
            bd.child("pastilleros").child(PASTILLERO_ID).updateChildrenAsync(cambios).get(10, TimeUnit.SECONDS);
            System.out.println("Stock nuevo guardado (sesión " + sesion + "): " + pesos + " g");
            guardarPesaje(sesion, pesos.size());
        } catch (Exception e) {
            System.out.println("No se pudo guardar el stock nuevo: " + e.getMessage());
        } finally {
            relleno.pesajeGuardado(sesion);
            publicarRelleno();
        }
    }

    /** modoRelleno/pesaje = {sesion, momento, cajones}: la App ve cuántos cajones se han pesado. */
    private static void guardarPesaje(long sesion, int cajones) {
        long momento = ahoraServidor();
        refRelleno().runTransaction(new Transaction.Handler() {
            @Override
            public Transaction.Result doTransaction(MutableData nodo) {
                Long inicio = nodo.child("inicio").getValue(Long.class);
                Long pesada = nodo.child("pesaje").child("sesion").getValue(Long.class);
                // Solo en el relleno que se ha pesado y ya terminado, y una vez
                if (inicio == null || inicio != sesion
                        || !Boolean.FALSE.equals(nodo.child("activo").getValue(Boolean.class))
                        || (pesada != null && pesada == sesion)) {
                    return Transaction.abort();
                }
                nodo.child("pesaje").child("sesion").setValue(sesion);
                nodo.child("pesaje").child("momento").setValue(momento);
                nodo.child("pesaje").child("cajones").setValue(cajones);
                return Transaction.success(nodo);
            }

            @Override
            public void onComplete(DatabaseError error, boolean guardado, DataSnapshot datos) {
                if (error != null) {
                    System.out.println("No se pudo apuntar el pesaje: " + error.getMessage());
                } else if (guardado) {
                    System.out.println("Pesaje apuntado: " + cajones + " de " + PesajeRelleno.CAJONES + " cajones");
                }
            }
        });
    }

    private static String horaDe(long milis) {
        return java.time.Instant.ofEpochMilli(milis).atZone(ZONA).toLocalTime().format(DateTimeFormatter.ISO_LOCAL_TIME);
    }

    private static String texto(String s) {
        return s == null ? "" : s.replace("\"", "'").replace("\\", "");
    }
}