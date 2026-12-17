# Ejecutar sobre el APK Debug ya instalado en un emulador de pruebas.
param([string]$Adb = "adb", [string]$Serial = "emulator-5554")
$ErrorActionPreference = 'Stop'
$package = 'ar.edu.dai.robotmonitor'
$root = Split-Path -Parent $PSScriptRoot

function Invoke-Device([string]$Command) {
    $result = & $Adb -s $Serial shell $Command
    if ($LASTEXITCODE -ne 0) { throw "Falló ADB: $Command" }
    return $result
}

function Select-Scenario([string]$Name) {
    & "$root/cambiar-mock.ps1" -Archivo "$root/escenarios/$Name.json" -Adb $Adb
    if ($LASTEXITCODE -ne 0) { throw "No se pudo cargar $Name" }
}

function Start-Monitor {
    Invoke-Device "am start -W -n $package/.MainActivity" | Out-Null
    Start-Sleep -Milliseconds 1500
    return (Invoke-Device "pidof $package").Trim()
}

function Read-Monitor {
    for ($i = 0; $i -lt 5; $i++) {
        $xml = (& $Adb -s $Serial exec-out uiautomator dump /dev/tty) -join ''
        if ($xml -match '(?s)<hierarchy.*</hierarchy>') {
            $document = [xml]$Matches[0]
            $nodes = $document.SelectNodes("//node[@package='$package' and @text!='']")
            if ($nodes.Count -and !($nodes.text -match 'Consultando flota')) {
                Write-Host ($nodes.text -join ' | ')
                return $nodes
            }
        }
        Start-Sleep -Milliseconds 500
    }
    throw 'No se encontró una pantalla de Robot Monitor con la consulta terminada.'
}

function Get-Requests([string]$ProcessId) {
    $log = & $Adb -s $Serial logcat -d "--pid=$ProcessId" -s RobotMock:I
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo consultar Logcat' }
    return $log | Where-Object { $_ -match ' (GET|POST) /robots' }
}

function Get-FirstTap($Screen) {
    $button = $Screen | Where-Object { $_.text -eq 'Solicitar operación' } | Select-Object -First 1
    if ($button.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { throw 'Falta botón' }
    $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
    $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    return "input tap $x $y"
}

if ($Serial -notmatch '^emulator-\d+$') { throw 'Se requiere un emulador de pruebas' }
$previousSerial = $env:ANDROID_SERIAL
$env:ANDROID_SERIAL = $Serial
try {
    Invoke-Device "run-as $package test ! -e files/mock_config.json" | Out-Null
} catch {
    $env:ANDROID_SERIAL = $previousSerial
    throw 'Se requiere el APK Debug instalado sin un mock privado preexistente.'
}

try {
    Invoke-Device "am force-stop $package" | Out-Null
    Select-Scenario 'threshold'
    $first = Start-Monitor
    $before = Read-Monitor
    if ($before.text -notcontains 'IDLE · Batería 20 %') { throw 'Falta R02 al 20 %' }
    # Cambiar la próxima respuesta del POST sin pedir otra flota.
    Select-Scenario 'operation_timeout'
    Invoke-Device (Get-FirstTap $before) | Out-Null
    Start-Sleep -Milliseconds 2200
    $unknown = Read-Monitor
    if (!($unknown.text -match 'Resultado desconocido')) { throw 'No se detectó el timeout del POST' }
    Invoke-Device "am force-stop $package" | Out-Null
    Select-Scenario 'http_error'
    $second = Start-Monitor
    $after = Read-Monitor
    $retried = @(Get-Requests $second)
    Write-Host ($retried -join [Environment]::NewLine)
    if ($second -eq $first -or $after.text -notcontains 'IDLE · Batería 20 %' -or
        !($after.text -match 'Mostrando datos guardados') -or $retried.Count -ne 1 -or
        $retried[0] -notmatch 'GET /robots .*mode=HTTP_ERROR') { throw 'Falló recuperación de Room o hubo reenvío' }
    Write-Host "OK Room tras HTTP 503 y sin reenvío del resultado desconocido. PID $first -> $second"

    Invoke-Device "am force-stop $package" | Out-Null
    Select-Scenario 'operation_timeout'
    $third = Start-Monitor
    $screen = Read-Monitor
    $tap = Get-FirstTap $screen
    # El interceptor espera 1800 ms antes de responder.
    Invoke-Device "$tap; sleep 0.55; am force-stop $package" | Out-Null
    $sent = @(Get-Requests $third)
    Write-Host ($sent -join [Environment]::NewLine)
    if (@($sent -match 'POST /robots/R01/operations .*mode=TIMEOUT').Count -ne 1) {
        throw 'No se pudo cortar una solicitud en vuelo'
    }
    Select-Scenario 'timeout'
    $fourth = Start-Monitor
    $reopened = Read-Monitor
    $requests = @(Get-Requests $fourth)
    Write-Host ($requests -join [Environment]::NewLine)
    if ($third -eq $fourth -or $reopened.text -notcontains 'IDLE · Batería 15 %' -or
        !($reopened.text -match 'Mostrando datos guardados') -or
        $requests.Count -ne 1 -or $requests[0] -notmatch 'GET /robots .*mode=TIMEOUT') {
        throw 'Falló persistencia o hubo un reenvío'
    }
    Write-Host "OK Room tras timeout y sin reenvío. PID $third -> $fourth"

    Invoke-Device "am force-stop $package" | Out-Null
    Select-Scenario 'empty'
    $fifth = Start-Monitor
    $empty = Read-Monitor
    $lastSync = $empty.text -match '^Último éxito'
    if ($empty.text -notcontains 'Flota vacía confirmada.' -or !$lastSync) {
        throw 'La respuesta vacía debe registrar una sincronización exitosa.'
    }
    Invoke-Device "am force-stop $package" | Out-Null
    Select-Scenario 'http_error'
    $sixth = Start-Monitor
    $recovered = Read-Monitor
    if ($sixth -eq $fifth -or !($recovered.text -match 'Última flota confirmada vacía') -or
        $recovered.text -notcontains $lastSync[0] -or $recovered.text -notcontains 'Error HTTP 503') {
        throw 'Falta el último vacío válido, su hora o el error 503.'
    }
    Write-Host "OK flota vacía y hora conservadas tras reinicio y HTTP 503. PID $fifth -> $sixth"
} finally {
    $env:ANDROID_SERIAL = $previousSerial
    Invoke-Device "run-as $package rm -f files/mock_config.json" | Out-Null
    Invoke-Device "am force-stop $package" | Out-Null
    Start-Monitor | Out-Null
}
