# T105 – Modo relleno (H019)

Cuando el cuidador rellena el pastillero abre los 4 cajones. Con el modo relleno activo esas
aperturas **no** se registran como tomas y **no** se guardan los avisos de cajón equivocado,
pastilla no cogida, cajón abierto ni stock bajo. Al salir (a mano o a los 10 minutos) el
pastillero pesa los cajones y ese peso se guarda como stock nuevo.

> El diagrama de flujo T104 no está en el repositorio. Todo lo que depende de él (qué cajón se
> ilumina y en qué orden se rellenan) está marcado como **PENDIENTE T104**.

## 1. Firebase

`pastilleros/{idPastillero}/modoRelleno` (la clave es el **ID del pastillero**, como `estado`;
el paciente va dentro, en `uid`):

| Campo       | Quién lo escribe | Qué es |
|-------------|------------------|--------|
| `activo`    | App / pasarela   | `true` mientras se rellena |
| `inicio`    | App              | Hora de activación del **servidor** (`ServerValue.TIMESTAMP`). Es también la *sesión* del relleno |
| `uid`       | App              | Paciente vinculado al pastillero al activarlo |
| `por`       | App              | Cuidador que lo activó |
| `fin`       | App / pasarela   | Hora del fin. A mano: hora del servidor. Por tiempo: `inicio + 600000` |
| `motivoFin` | App / pasarela   | `manual` o `tiempo` |
| `finPor`    | App              | Cuidador que lo terminó (solo a mano) |
| `pesaje`    | pasarela         | `{sesion, momento, cajones}`: cuántos cajones tienen peso nuevo (0 = ninguno) |

`pastilleros/{idPastillero}/stock/{cajon}` = `{peso (g), momento, uid, sesion}`: solo la pasarela,
solo con pesos válidos. Un cajón sin peso válido conserva su stock anterior.

### Reglas (`firebase/database.rules.json`)

- Leer `modoRelleno` y `stock`: la pasarela, el paciente vinculado **ahora** y sus cuidadores.
- Activar: solo un cuidador del paciente vinculado ahora, con `inicio === now`, `por === auth.uid`
  y si no hay otro relleno activo (o el activo ya ha pasado sus 10 minutos).
- Terminar: un cuidador, el **mismo** relleno (mismo `inicio`, `uid`, `por`), con `fin === now`.
- Nadie lo puede borrar desde la App ni ponerlo a nombre de otro paciente.
- La pasarela escribe por el `.write` que ya tenía en `pastilleros/{id}`.

**Orden de despliegue:** primero las reglas, después la pasarela nueva. Sin las reglas la
pasarela no puede leer `modoRelleno` y, por seguridad, deja de registrar aperturas.

## 2. MQTT

| Tema | Sentido | Retenido | Contenido |
|------|---------|----------|-----------|
| `pillsense/{uid}/relleno` | pasarela → pastillero | **sí**, QoS 1 | ver abajo |
| `pillsense/{uid}/pesos`   | pastillero → pasarela | **no**, QoS 1 | `{"sesion":S,"pesos":[g1,g2,g3,g4]}` |
| `pillsense/{uid}/cajon/{n}` | pastillero → pasarela | no | `abierto` / `cerrado` (igual que T082) |
| `pillsense/{uid}/evento/{tipo}` | pastillero → pasarela | no | igual que T091 |

`pillsense/{uid}/relleno`:

- `{"activo":true,"sesion":S,"fin":F}` → entrar en modo relleno hasta `F` (ms, hora del servidor).
- `{"activo":false,"sesion":S,"pesar":true}` → salir del modo y pesar los 4 cajones de la sesión `S`.
- `{"activo":false,"sesion":S}` / `{"activo":false}` → funcionamiento normal.

Es retenido para que el pastillero lo sepa aunque se reinicie o se conecte tarde. La pasarela lo
vuelve a publicar al reconectar con Mosquitto.

`pillsense/{uid}/pesos`: gramos de los cajones 1–4 en orden; `null` si un cajón no se ha podido
pesar. Se ignoran: los retenidos, los de otra sesión, los repetidos y los que llegan después de
2 minutos. El firmware los tiene que publicar **sin** retener: un mensaje retenido solo se
reconoce como tal cuando llega al suscribirse (al arrancar o reconectar la pasarela); si la
pasarela ya estaba suscrita, MQTT se lo entrega como un mensaje normal. Un peso negativo, no numérico o mayor que 5000 g se descarta (el máximo está
**pendiente de confirmar** con el equipo de hardware según la célula de carga).

## 3. Pasarela (`ModoRelleno`, `PesajeRelleno`, `Pasarela`)

Fases: `DESCONOCIDA` (aún no ha leído Firebase) → `NORMAL` ⇄ `ACTIVO` → `PESANDO` → `NORMAL`.

- **DESCONOCIDA**: una apertura o un aviso de cajón/peso espera hasta 15 s a saber el modo; si
  sigue sin saberse no se registra (mejor no registrar que registrar mal).
- **ACTIVO**: las tapas se siguen (`EstadoTapas`), pero una apertura no es una toma. Los 4 avisos
  no se guardan. El resto (humedad, sin conexión, tomas olvidadas) sigue igual.
- **Fin** (a mano o a los 10 min, mismo camino): se publica `pesar:true`. Las aperturas vuelven a
  ser tomas; una tapa abierta durante el relleno y que sigue abierta no cuenta hasta que se cierra
  y se vuelve a abrir. Los avisos de peso siguen parados hasta guardar el stock (o 2 min).
- **10 minutos**: la pasarela lo comprueba cada segundo con la hora del servidor
  (`inicio + 10 min`), así que no depende de la App ni se reinicia si se reinicia la pasarela,
  la App o el pastillero. Guarda el fin con una transacción (solo si sigue activo el mismo relleno).
- **Reinicio de la pasarela**: lee `modoRelleno`; si sigue activo continúa con el tiempo que
  quedaba; si ya pasaron los 10 min lo termina; si terminó sin pesar (pasarela parada) pide pesar.

## 4. Firmware ESP32 / M5Stack – cambios necesarios (PENDIENTE: el código no está en el repo)

1. Suscribirse a `pillsense/{uid}/relleno` (QoS 1) con el resto de temas.
2. Con `activo:true`:
   - Mostrar **"Modo relleno"** en la pantalla del M5Stack.
   - Encender el LED del cajón que toca rellenar (**PENDIENTE T104**: orden y criterio).
   - No hacer sonar ni encender avisos locales de cajón equivocado, pastilla no cogida, cajón
     abierto ni stock bajo. No publicar esos eventos (la pasarela igualmente los descarta).
   - Seguir publicando `abierto`/`cerrado` de las tapas como siempre.
   - Opcional: salir solo cuando llegue `fin` aunque no llegue el mensaje de la pasarela (sin
     ese mensaje no se guardará el stock).
3. Con `pesar:true` y una sesión que no se haya pesado aún:
   - Esperar a que las tapas estén cerradas y el peso estable, pesar los 4 cajones.
   - Usar esos pesos como **referencia nueva** para stock bajo / pastilla no cogida **antes** de
     volver a activar esos avisos.
   - Publicar `pillsense/{uid}/pesos` (sin retener) con la misma `sesion`; `null` en los cajones
     que no se hayan podido pesar.
4. El buffer de PubSubClient (256 B por defecto) es suficiente para estos mensajes.

Ejemplo **de prueba, no de producción**: `pasarela/prueba_T105_esp32/prueba_T105_esp32.ino`
(un cajón, un LED, peso simulado). Simulación sin hardware: `pasarela/prueba_T105.ps1`.
