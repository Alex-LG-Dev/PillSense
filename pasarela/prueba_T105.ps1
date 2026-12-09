# T105 - Prueba del modo relleno sin hardware.
# Simula el pastillero con mosquitto_pub / mosquitto_sub, con los mismos temas que el firmware:
#   pillsense/{uid}/relleno      (lo publica la pasarela, retenido)  -> se lee aqui
#   pillsense/{uid}/cajon/{n}    "abierto" / "cerrado"              -> tapas
#   pillsense/{uid}/evento/{tipo} texto                              -> avisos del pastillero
#   pillsense/{uid}/pesos        {"sesion":S,"pesos":[g1,g2,g3,g4]}  -> pesos al salir del modo
#
# Requisitos:
#  - Mosquitto en marcha en localhost:1883.
#  - La pasarela en marcha y vinculada a un PACIENTE DE PRUEBA, con -Dpasarela.soloVinculado=true
#    (y -Dpastillero.id=pastillero_t097 si se usa el pastillero de prueba).
#  - Las reglas de Firebase con modoRelleno y stock (firebase/database.rules.json) publicadas.
#  - El modo relleno se activa y se termina desde la App (pestana Pastillero del cuidador).
#
# Uso:  powershell -ExecutionPolicy Bypass -File pasarela\prueba_T105.ps1 -Uid <uidPaciente> -Paso <paso>
#   estado          muestra el estado retenido de pillsense/{uid}/relleno
#   abrir           abre y cierra los 4 cajones (con el modo activo no tiene que marcar ninguna toma)
#   avisos          manda los 4 avisos que se paran en modo relleno y uno de humedad (que no se para)
#   pesos           manda los pesos de la sesion que se esta pesando (-Pesos "12.5,8,null,20")
#   pesosRepetidos  manda los mismos pesos dos veces (el segundo se tiene que ignorar)
#   pesosViejos     manda pesos de una sesion que no es la actual (se tienen que ignorar)
#   pesosRetenidos  deja los pesos retenidos en Mosquitto. A un cliente ya suscrito le llegan como un
#                   mensaje normal (asi funciona MQTT); para probarlos hay que reiniciar la pasarela:
#                   al volver a suscribirse le llegan retenidos y los tiene que ignorar. Luego: limpiar
#   limpiar         borra los pesos retenidos de Mosquitto
# Se mira el resultado en la consola de la pasarela y en Firebase / la App.

param(
    [Parameter(Mandatory = $true)] [string] $Uid,
    [Parameter(Mandatory = $true)]
    [ValidateSet("estado", "abrir", "avisos", "pesos", "pesosRepetidos", "pesosViejos", "pesosRetenidos", "limpiar")]
    [string] $Paso,
    [string] $Pesos = "12.5,8,0,20.1",
    [string] $Mosquitto = "C:\Program Files\mosquitto",
    [string] $Broker = "localhost"
)

$pub = Join-Path $Mosquitto "mosquitto_pub.exe"
$sub = Join-Path $Mosquitto "mosquitto_sub.exe"

function Publicar([string] $tema, [string] $texto, [switch] $Retenido) {
    # Windows PowerShell (antes de la 7.3) quita las comillas dobles al pasar argumentos a un .exe:
    # sin escaparlas, mosquitto_pub mandaria {sesion:1,...} y la pasarela lo rechazaria como no valido.
    $argumento = $texto
    if ($PSVersionTable.PSVersion -lt [version] "7.3") { $argumento = $texto -replace '"', '\"' }
    if ($Retenido) { & $pub -h $Broker -q 1 -r -t $tema -m $argumento }
    else { & $pub -h $Broker -q 1 -t $tema -m $argumento }
    Write-Host "$((Get-Date).ToString('HH:mm:ss'))  $tema -> $texto"
}

function Leer-Relleno {
    # El estado es retenido: mosquitto_sub lo recibe nada mas suscribirse
    $texto = & $sub -h $Broker -t "pillsense/$Uid/relleno" -C 1 -W 3 2>$null
    if (-not $texto) { return $null }
    return ($texto | Out-String).Trim()
}

function Mensaje-Pesos([string] $sesion) {
    return '{"sesion":' + $sesion + ',"pesos":[' + $Pesos + ']}'
}

$relleno = Leer-Relleno
Write-Host "Estado retenido de pillsense/$Uid/relleno: $relleno" -ForegroundColor Cyan

switch ($Paso) {
    "estado" { }
    "limpiar" {
        & $pub -h $Broker -q 1 -r -n -t "pillsense/$Uid/pesos"
        Write-Host "Pesos retenidos borrados de pillsense/$Uid/pesos"
    }
    "abrir" {
        for ($cajon = 1; $cajon -le 4; $cajon++) {
            Publicar "pillsense/$Uid/cajon/$cajon" "abierto"
            Start-Sleep -Milliseconds 700
            Publicar "pillsense/$Uid/cajon/$cajon" "cerrado"
            Start-Sleep -Milliseconds 300
        }
        Write-Host "Esperado con el modo activo: 'Cajon N abierto en modo relleno: no es una toma' (x4)."
    }
    "avisos" {
        foreach ($tipo in @("cajon_equivocado", "pastilla_no_cogida", "cajon_abierto", "stock_bajo")) {
            Publicar "pillsense/$Uid/evento/$tipo" "Prueba T105 ($tipo)"
        }
        Publicar "pillsense/$Uid/evento/humedad" "Prueba T105 (humedad, no se para)"
        Write-Host "Esperado con el modo activo: 4 x 'Aviso ... no guardado: modo relleno' y el de humedad guardado."
    }
    default {
        if (-not $relleno) { Write-Host "No hay estado de relleno retenido." -ForegroundColor Red; exit 1 }
        $estado = $relleno | ConvertFrom-Json
        $sesion = [string] $estado.sesion
        if ($Paso -eq "pesosViejos") { $sesion = [string] ([int64] $sesion - 600000) }
        if (-not $sesion) { Write-Host "El estado no tiene sesion." -ForegroundColor Red; exit 1 }
        if (-not $estado.pesar -and $Paso -ne "pesosViejos") {
            Write-Host "Aviso: la pasarela no esta pidiendo pesar (pesar != true). Los pesos se ignoraran." -ForegroundColor Yellow
        }
        $mensaje = Mensaje-Pesos $sesion
        if ($Paso -eq "pesosRetenidos") {
            Publicar "pillsense/$Uid/pesos" $mensaje -Retenido
            Write-Host "Reinicia ahora la pasarela: tiene que escribir 'Ignorados: pesos retenidos (son de antes)'."
            Write-Host "Despues borra el retenido con -Paso limpiar." -ForegroundColor Yellow
        } else {
            Publicar "pillsense/$Uid/pesos" $mensaje
            if ($Paso -eq "pesosRepetidos") { Publicar "pillsense/$Uid/pesos" $mensaje }
        }
    }
}
