# T082 - Prueba sin hardware: registrar la toma al abrir la tapa de un cajon.
# Simula el pastillero con mosquitto_pub en pillsense/{uid}/cajon/{n}, igual que el ESP32
# (tapas.cpp: "abierto" al abrir, "cerrado" al cerrar, sin retain).
#
# Requisitos:
#  - Mosquitto en marcha en localhost:1883.
#  - La pasarela en marcha y vinculada a un PACIENTE DE PRUEBA (vinculo.txt), con
#    -Dpasarela.soloVinculado=true para no tocar a los demas pacientes.
#  - En la App (paciente de prueba), en el cajon elegido:
#      * dos pastillas a la MISMA hora, ya pasada y con la hora limite sin llegar
#        (p. ej. ahora 10:20 -> 10:15 Omeprazol y 10:15 Paracetamol, limite 10:45),
#      * otra mas tarde en el mismo cajon (p. ej. 11:30) para ver que esa NO se marca.
#  - La pestana Hoy abierta en la App.
#
# Uso:  powershell -ExecutionPolicy Bypass -File pasarela\prueba_T082.ps1 -Uid <uidPacientePrueba> -Cajon 1
# Se mira el resultado en la consola de la pasarela y en la pestana Hoy (no lee Firebase).

param(
    [Parameter(Mandatory = $true)] [string] $Uid,
    [ValidateRange(1, 4)] [int] $Cajon = 1,
    [string] $Mosquitto = "C:\Program Files\mosquitto",
    [string] $Broker = "localhost"
)

$pub = Join-Path $Mosquitto "mosquitto_pub.exe"
$tema = "pillsense/$Uid/cajon/$Cajon"

function Publicar([string] $texto) {
    & $pub -h $Broker -q 1 -t $tema -m $texto
    Write-Host "$((Get-Date).ToString('HH:mm:ss'))  $tema -> $texto"
}

Write-Host "1) Tapa cerrada: no se debe crear ningun registro." -ForegroundColor Cyan
Publicar "cerrado"
Start-Sleep -Seconds 3

Write-Host "2) Tapa abierta: se marcan JUNTAS todas las pastillas de esa hora y ese cajon." -ForegroundColor Cyan
Publicar "abierto"
Start-Sleep -Seconds 5
Write-Host "   Esperado: 'Cajon N abierto: toma de las HH:mm -> [id1, id2]' y una linea"
Write-Host "   'marcada como tomada' por pastilla. En Hoy pasan a verde solas."

Write-Host "3) 'abierto' repetido sin 'cerrado' (mensaje duplicado): no se marca nada mas." -ForegroundColor Cyan
Publicar "abierto"
Publicar "abierto"
Start-Sleep -Seconds 3
Write-Host "   Esperado: 'Ignorado: el cajon N ya estaba abierto (mensaje repetido)'."

Write-Host "4) Se cierra y se vuelve a abrir: no se marca la toma de mas tarde ni cambia horaReal." -ForegroundColor Cyan
Publicar "cerrado"
Start-Sleep -Seconds 2
Publicar "abierto"
Start-Sleep -Seconds 5
Write-Host "   Esperado: 'ninguna toma suya esta en su hora: no se marca nada'."
Write-Host "   En Firebase, registros/$Uid/<hoy>/<idToma> sigue con la misma horaReal."
Publicar "cerrado"
