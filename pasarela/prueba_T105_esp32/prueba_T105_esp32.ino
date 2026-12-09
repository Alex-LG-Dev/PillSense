// T105 - Prueba física del modo relleno con un ESP32 suelto (NO es el firmware del pastillero).
// Sirve para probar la pasarela y la App con hardware real mientras no está el firmware del
// M5Stack. Es el montaje de prueba_T082 (un reed o botón = la tapa de UN cajón) más un LED.
//
// Qué hace (contrato MQTT del modo relleno, ver docs/T105_MODO_RELLENO.md):
//  - Escucha pillsense/{uid}/relleno (retenido, lo publica la pasarela):
//      {"activo":true,"sesion":S,"fin":F}       -> enciende el LED y escribe "Modo relleno"
//      {"activo":false,"sesion":S,"pesar":true} -> apaga el LED, "pesa" y publica los pesos
//      {"activo":false,...}                     -> funcionamiento normal
//  - Publica la tapa como siempre: pillsense/{uid}/cajon/{n} "abierto"/"cerrado" (sin retener).
//    La pasarela es la que decide que en modo relleno una apertura NO es una toma.
//  - Al pesar publica pillsense/{uid}/pesos (sin retener):
//      {"sesion":S,"pesos":[g1,g2,g3,g4]}   (null = ese cajón no se ha podido pesar)
//
// LIMITACIONES (a propósito): no tiene célula de carga ni pantalla. El "peso" es PESO_SIMULADO_G
// para el cajón CAJON y null para los demás. Qué cajón se ilumina y en qué orden se rellenan
// los cajones lo tiene que decidir el diagrama T104: aquí se enciende siempre el LED de CAJON.
//
// Conexión: reed o botón entre PIN_TAPA y GND (pull-up interno); LED + resistencia en PIN_LED.
// Librería: PubSubClient (Nick O'Leary). Placa: cualquier ESP32.

#include <WiFi.h>
#include <PubSubClient.h>

// ---------- Rellenar antes de cargar (no subir estos datos al repositorio) ----------
const char* WIFI_SSID     = "TU_WIFI";
const char* WIFI_PASSWORD = "TU_CONTRASENA";
const char* BROKER        = "192.168.1.100";        // IP del PC o Raspberry con Mosquitto
const int   PUERTO        = 1883;
const char* UID_PACIENTE  = "UID_PACIENTE_PRUEBA";  // el uid del paciente vinculado (vinculo.txt)
const int   CAJON         = 1;                      // 1..4
// Peso que se manda para CAJON al salir del modo. Pon NAN para probar "sin peso válido".
const float PESO_SIMULADO_G = 25.0;
// ----------------------------------------------------------------------------------

const int PIN_TAPA = 4;
const int PIN_LED  = 2;                 // LED de la placa en muchos ESP32
const unsigned long ANTIRREBOTE_MS = 50;

WiFiClient red;
PubSubClient mqtt(red);
char temaTapa[96], temaRelleno[96], temaPesos[96];

int estadoEstable, ultimaLectura;
unsigned long cambioLectura = 0;
bool enRelleno = false;
char sesionPesada[24] = "";             // para no pesar dos veces la misma sesión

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
    String id = "prueba-t105-" + String((uint32_t) ESP.getEfuseMac(), HEX);
    Serial.print("Conectando a Mosquitto... ");
    if (mqtt.connect(id.c_str())) {
      Serial.println("OK");
      mqtt.subscribe(temaRelleno, 1);   // el retenido llega enseguida
    } else {
      Serial.print("fallo, rc=");
      Serial.println(mqtt.state());
      delay(2000);
    }
  }
}

// Copia el número que va después de "clave": en el JSON (solo dígitos). false si no está.
bool leerNumero(const char* json, const char* clave, char* destino, size_t tam) {
  const char* p = strstr(json, clave);
  if (!p) return false;
  p = strchr(p, ':');
  if (!p) return false;
  p++;
  while (*p == ' ') p++;
  size_t n = 0;
  while (*p >= '0' && *p <= '9' && n + 1 < tam) destino[n++] = *p++;
  destino[n] = '\0';
  return n > 0;
}

void publicarPesos(const char* sesion) {
  char pesos[4][16];
  for (int i = 0; i < 4; i++) strcpy(pesos[i], "null");
  if (!isnan(PESO_SIMULADO_G)) snprintf(pesos[CAJON - 1], sizeof(pesos[0]), "%.1f", PESO_SIMULADO_G);

  char json[128];
  snprintf(json, sizeof(json), "{\"sesion\":%s,\"pesos\":[%s,%s,%s,%s]}",
           sesion, pesos[0], pesos[1], pesos[2], pesos[3]);
  bool ok = mqtt.publish(temaPesos, json, false);   // sin retener: unos pesos viejos no valen
  Serial.printf("%s -> %s (%s)\n", temaPesos, json, ok ? "enviado" : "ERROR");
}

void alLlegar(char* tema, byte* datos, unsigned int largo) {
  char json[256];
  largo = min(largo, (unsigned int) sizeof(json) - 1);
  memcpy(json, datos, largo);
  json[largo] = '\0';
  Serial.printf("%s -> %s\n", tema, json);

  char sesion[24] = "";
  leerNumero(json, "\"sesion\"", sesion, sizeof(sesion));
  bool activo = strstr(json, "\"activo\":true") != NULL;
  bool pesar = strstr(json, "\"pesar\":true") != NULL;

  if (activo) {
    enRelleno = true;
    digitalWrite(PIN_LED, HIGH);
    Serial.println("=== Modo relleno ===");   // en el M5Stack: texto en la pantalla
    return;
  }
  if (enRelleno) Serial.println("Fin del modo relleno");
  enRelleno = false;
  digitalWrite(PIN_LED, LOW);
  if (pesar && sesion[0] != '\0' && strcmp(sesion, sesionPesada) != 0) {
    strncpy(sesionPesada, sesion, sizeof(sesionPesada) - 1);
    delay(500);                         // el firmware real esperaría a que el peso se estabilice
    publicarPesos(sesion);
  }
}

void setup() {
  Serial.begin(115200);
  pinMode(PIN_TAPA, INPUT_PULLUP);
  pinMode(PIN_LED, OUTPUT);
  digitalWrite(PIN_LED, LOW);
  snprintf(temaTapa, sizeof(temaTapa), "pillsense/%s/cajon/%d", UID_PACIENTE, CAJON);
  snprintf(temaRelleno, sizeof(temaRelleno), "pillsense/%s/relleno", UID_PACIENTE);
  snprintf(temaPesos, sizeof(temaPesos), "pillsense/%s/pesos", UID_PACIENTE);

  conectarWifi();
  mqtt.setServer(BROKER, PUERTO);
  mqtt.setCallback(alLlegar);
  conectarMqtt();

  estadoEstable = digitalRead(PIN_TAPA);   // arrancar no es abrir la tapa: no se publica
  ultimaLectura = estadoEstable;
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) conectarWifi();
  if (!mqtt.connected()) conectarMqtt();
  mqtt.loop();

  int lectura = digitalRead(PIN_TAPA);
  if (lectura != ultimaLectura) {
    ultimaLectura = lectura;
    cambioLectura = millis();
  }
  if (lectura != estadoEstable && millis() - cambioLectura >= ANTIRREBOTE_MS) {
    estadoEstable = lectura;
    const char* texto = estadoEstable == HIGH ? "abierto" : "cerrado";
    bool ok = mqtt.publish(temaTapa, texto, false);
    Serial.printf("%s -> %s (%s)%s\n", temaTapa, texto, ok ? "enviado" : "ERROR",
                  enRelleno ? " [modo relleno: la pasarela no lo cuenta como toma]" : "");
  }
}
