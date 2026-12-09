// T082 - Prueba física con un ESP32 suelto y un botón o un reed (interruptor magnético).
// Hace lo mismo que el pastillero al abrir/cerrar una tapa: publica por MQTT
//   pillsense/{uidPaciente}/cajon/{n} -> "abierto" / "cerrado"
// La pasarela (Raspberry o PC) es la que escribe en Firebase. Aquí NO hay claves de Firebase.
//
// Conexión (sin resistencias, usa el pull-up interno):
//   reed o botón entre PIN_TAPA y GND.
//   Reed: imán cerca = tapa cerrada (LOW). Se quita el imán = tapa abierta (HIGH).
//   Botón: sin pulsar = "abierta" (HIGH), pulsado = "cerrada" (LOW).
//
// Librería: PubSubClient (Nick O'Leary). Placa: cualquier ESP32.

#include <WiFi.h>
#include <PubSubClient.h>

// ---------- Rellenar antes de cargar (no subir estos datos al repositorio) ----------
const char* WIFI_SSID     = "TU_WIFI";
const char* WIFI_PASSWORD = "TU_CONTRASENA";
const char* BROKER        = "192.168.1.100";   // IP del PC o Raspberry con Mosquitto
const int   PUERTO        = 1883;
const char* UID_PACIENTE  = "UID_PACIENTE_PRUEBA";   // el uid del paciente vinculado (vinculo.txt)
const int   CAJON         = 1;                       // 1..4
// ----------------------------------------------------------------------------------

const int PIN_TAPA = 4;                 // GPIO del reed o del botón
const unsigned long ANTIRREBOTE_MS = 50;

WiFiClient red;
PubSubClient mqtt(red);
char tema[96];

int estadoEstable;                      // HIGH = abierta, LOW = cerrada
int ultimaLectura;
unsigned long cambioLectura = 0;

void conectarWifi() {
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.print("Conectando WiFi");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.print("\nWiFi OK, IP: ");
  Serial.println(WiFi.localIP());
}

void conectarMqtt() {
  while (!mqtt.connected()) {
    String id = "prueba-t082-" + String((uint32_t) ESP.getEfuseMac(), HEX);
    Serial.print("Conectando a Mosquitto... ");
    if (mqtt.connect(id.c_str())) {
      Serial.println("OK");
    } else {
      Serial.print("fallo, rc=");
      Serial.println(mqtt.state());
      delay(2000);
    }
  }
}

void publicar(const char* texto) {
  // Sin retain: una apertura vieja no se tiene que repetir cuando la pasarela se reconecta
  bool ok = mqtt.publish(tema, texto, false);
  Serial.printf("%s -> %s (%s)\n", tema, texto, ok ? "enviado" : "ERROR");
}

void setup() {
  Serial.begin(115200);
  pinMode(PIN_TAPA, INPUT_PULLUP);
  snprintf(tema, sizeof(tema), "pillsense/%s/cajon/%d", UID_PACIENTE, CAJON);

  conectarWifi();
  mqtt.setServer(BROKER, PUERTO);
  conectarMqtt();

  // Estado inicial: no se publica nada al arrancar (arrancar no es abrir la tapa)
  estadoEstable = digitalRead(PIN_TAPA);
  ultimaLectura = estadoEstable;
  Serial.println(estadoEstable == HIGH ? "Tapa abierta al arrancar" : "Tapa cerrada al arrancar");
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) conectarWifi();
  if (!mqtt.connected()) conectarMqtt();
  mqtt.loop();

  // Antirrebote: el cambio solo cuenta si la lectura se mantiene ANTIRREBOTE_MS
  int lectura = digitalRead(PIN_TAPA);
  if (lectura != ultimaLectura) {
    ultimaLectura = lectura;
    cambioLectura = millis();
  }
  if (lectura != estadoEstable && millis() - cambioLectura >= ANTIRREBOTE_MS) {
    estadoEstable = lectura;
    publicar(estadoEstable == HIGH ? "abierto" : "cerrado");
  }
}
