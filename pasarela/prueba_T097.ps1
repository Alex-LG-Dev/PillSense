# T097 - Prueba de corte de conexion del pastillero sin hardware.
# Simula el M5Stack con mosquitto_sub (con Last Will) y mide cuanto tarda en llegar
# la notificacion "sin_conexion" al emulador del cuidador (adb logcat -s PillSenseT097).
#
# Requisitos: Mosquitto en marcha en localhost:1883, la pasarela en marcha y vinculada,
# y el emulador con la App abierta con la sesion del cuidador (adb en el PATH).
#
#   Escenario "corte":  conectado -> se mata el proceso (sin DISCONNECT) -> Last Will.
#                       Se mide desde el corte. Tiene que ser menos de 120 s.
#   Escenario "reposo": durmiendo:60 -> se mata el proceso (el Last Will NO debe avisar)
#                       -> no despierta. Se mide desde la hora a la que tenia que despertar.
#
# Uso:  powershell -ExecutionPolicy Bypass -File pasarela\prueba_T097.ps1 -Escenario corte
# Con un pastillero de prueba (pasarela con -Dpastillero.id=pastillero_t097):
#       powershell -ExecutionPolicy Bypass -File pasarela\prueba_T097.ps1 -Pastillero pastillero_t097

param(
    [ValidateSet("corte", "reposo")] [string] $Escenario = "corte",
    [string] $Mosquitto = "C:\Program Files\mosquitto",
    [string] $Pastillero = "pastillero_prueba",
    [int] $LimiteSegundos = 120
)

$tema = "pillsense/$Pastillero/estado"
$sub = Join-Path $Mosquitto "mosquitto_sub.exe"
$pub = Join-Path $Mosquitto "mosquitto_pub.exe"

# 1. "M5Stack" simulado: conexion abierta, keepalive 30 s y Last Will retenido "desconectado"
$m5 = Start-Process -FilePath $sub -PassThru -WindowStyle Hidden -ArgumentList @(
    "-h", "localhost", "-i", "m5stack-simulado", "-k", "30", "-t", "pillsense/$Pastillero/codigo",
    "--will-topic", $tema, "--will-payload", "desconectado", "--will-qos", "1", "--will-retain")
Start-Sleep -Seconds 2
& $pub -h localhost -r -q 1 -t $tema -m "conectado"
Write-Host "Publicado 'conectado'. Comprueba en la App que sale Conectado (espera 15 s)..."
Start-Sleep -Seconds 15

& adb logcat -c
if ($Escenario -eq "reposo") {
    & $pub -h localhost -r -q 1 -t $tema -m "durmiendo:60"
    Start-Sleep -Seconds 2
    Stop-Process -Id $m5.Id -Force       # el Last Will llega, pero esta dentro del reposo
    $inicio = (Get-Date).AddSeconds(58)  # hora a la que tenia que despertar
    Write-Host "Reposo de 60 s. No debe llegar nada antes de $($inicio.ToString('HH:mm:ss'))."
} else {
    Stop-Process -Id $m5.Id -Force       # corte sin DISCONNECT: Mosquitto publica el Last Will
    $inicio = Get-Date
    Write-Host "Corte a las $($inicio.ToString('HH:mm:ss')). Esperando la notificacion..."
}

# 2. Espera la linea del servicio FCM de la App
$fin = $inicio.AddSeconds($LimiteSegundos + 90)
while ((Get-Date) -lt $fin) {
    $linea = & adb logcat -d -s PillSenseT097:I | Select-String "sin_conexion recibido"
    if ($linea) {
        $segundos = [math]::Round(((Get-Date) - $inicio).TotalSeconds, 1)
        if ($segundos -lt 0) {
            Write-Host "FALLO: ha llegado antes de tiempo (durante el reposo)." -ForegroundColor Red
        } elseif ($segundos -le $LimiteSegundos) {
            Write-Host "OK: notificacion en $segundos s (limite $LimiteSegundos s)." -ForegroundColor Green
        } else {
            Write-Host "FALLO: notificacion en $segundos s (limite $LimiteSegundos s)." -ForegroundColor Red
        }
        exit 0
    }
    Start-Sleep -Seconds 1
}
Write-Host "FALLO: no ha llegado ninguna notificacion." -ForegroundColor Red
exit 1
