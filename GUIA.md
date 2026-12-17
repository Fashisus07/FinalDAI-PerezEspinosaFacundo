# Guía de defensa · Monitor de flota

## 1. De la pantalla a los datos

`MainActivity` obtiene el ViewModel con `by viewModels()`. `RobotRoute` recoge el StateFlow con `collectAsStateWithLifecycle`. La pantalla recibe el estado y las funciones para buscar, filtrar, consultar el operador, actualizar y solicitar. La UI no conoce el DAO ni los DTO de Retrofit.

`MonitorViewModel` inicia una consulta al crearse. Impide superponer actualizaciones y conserva el estado al rotar. `SavedStateHandle` permite restaurar filtro y búsqueda cuando Android reconstruye la tarea. Un cierre forzado no garantiza esa restauración. El reloj recalcula la antigüedad cada segundo con observadores activos y no realiza solicitudes de red.

`RobotRepository` transforma los DTO en entidades de Room y las filas observadas en objetos de dominio. `FleetRules` contiene las reglas puras. El directorio usa un GET independiente, público o local. No autentica ni autoriza operaciones.

## 2. Persistencia y fallos

El GET devuelve la flota completa. Al obtener una respuesta válida, una transacción borra la colección anterior, inserta la nueva y registra la hora en `sync_info`. Un 200 vacío es válido. Si una inserción falla, Room revierte la transacción completa. Si falla la consulta, la base conserva su contenido.

La lectura observable reúne robots y hora en una sola consulta. El ViewModel publica el éxito con una lectura posterior al commit para evitar que se presente la lista anterior como nueva. Una fila de sincronización permite diferenciar una flota vacía confirmada de una instalación que jamás recibió datos. La migración 1 → 2 crea la tabla de sincronización sin borrar robots ni inventar una hora para los datos antiguos.

## 3. Filtro y operaciones

Un robot es crítico por ERROR o batería inferior a 20 %. Un robot WORKING con batería suficiente puede no ser crítico y aun así tener bloqueada la operación. Para enviar se exige IDLE, batería desde 20 %, antigüedad de hasta 30.000 ms y ninguna solicitud pendiente para ese ID.

El botón y la acción consultan las mismas reglas. El ViewModel reserva el ID antes de suspender. El repositorio relee el robot desde Room y comprueba los datos con la hora actual antes del POST. Dos robots distintos pueden operar en paralelo. El estado de cada solicitud permanece en el ViewModel y no se persiste si el proceso termina.

El gateway puede aceptar o rechazar. Perder la respuesta deja el resultado desconocido. Ninguna de estas situaciones prueba ejecución física. La aplicación no reenvía automáticamente solicitudes al volver, girar la pantalla o recuperar la red.

## 4. Demostración en el emulador

Con Debug abierto, un solo dispositivo conectado y PowerShell en la raíz, ejecutar

```powershell
$adb = "$HOME/AppData/Local/Android/Sdk/platform-tools/adb.exe"
./cambiar-mock.ps1 -Archivo ./escenarios/normal.json -Adb $adb
```

Reemplazar el nombre de archivo y pulsar **Actualizar flota**. Observar la etiqueta RobotMock en Logcat para contar los GET y POST. La copia privada tiene prioridad y cambia el escenario sin recompilar ni borrar Room.

| Secuencia | Qué demostrar |
| --- | --- |
| normal → low_battery → recovered → threshold | Con Críticos activo y búsqueda vacía se ven 2, 3, 2 y 1 robots. Rotar, buscar por nombre e ID y volver a Todos. R02 con 20 % permite solicitar. |
| working → stale | R01 queda bloqueado por estado y luego por antigüedad. |
| custom → http_error → timeout | Se conservan los datos del JSON y la hora. Cerrar el proceso y reabrir con error. |
| empty → http_error | Se confirma el vacío y luego se informa el fallo junto con el último vacío válido. |
| normal → operation_rejected → operation_timeout | Solicitar en R01 después de cada actualización. Comparar aceptación, rechazo y resultado desconocido. Tocar dos veces, rotar y volver desde segundo plano. |
| operator_mock | Pulsar Consultar operador para ver el directorio local. Con normal, el directorio público depende de la red. |

Para volver al archivo incluido en el APK, retirar solo el JSON de prueba y pulsar Actualizar flota.

```powershell
& $adb shell run-as ar.edu.dai.robotmonitor rm -f files/mock_config.json
```

## 5. Repetir las comprobaciones

Usar un emulador de pruebas en vertical con el tamaño estándar de Medium Phone API 37. Las pruebas cambian la flota de laboratorio y cierran la aplicación. El script de proceso se detiene ante un JSON privado preexistente. Las pruebas conectadas de Gradle pueden desinstalar el APK al finalizar, por eso el paso siguiente instala Debug.

```powershell
./gradlew.bat :app:testDebugUnitTest :app:connectedDebugAndroidTest
./gradlew.bat :app:installDebug
$adb = "$HOME/AppData/Local/Android/Sdk/platform-tools/adb.exe"
& $adb devices
./pruebas/proceso.ps1 -Adb $adb -Serial emulator-5554
```

Usar PowerShell 7 y ajustar el número de emulador si corresponde. La clase MonitorEmulatorTest también puede ejecutarse desde Android Studio. El argumento de instrumentación `evidencias=true` habilita las capturas de la raíz Compose dentro de `files/evidencias` en el dispositivo. El APK de pruebas empaqueta los JSON desde escenarios. La aplicación utiliza su asset habitual.
