# Verificación del final de DAI

**17 de diciembre de 2026 · Debug · Medium Phone API 37 · 1080 × 2400 · 420 dpi**

Se verificaron los cuatro apartados de [la consigna](../CONSIGNA.md) con los 13 escenarios provistos. La ejecución terminó con **9 pruebas instrumentadas y 3 unitarias aprobadas**, más **3 comprobaciones de cierre forzado y reapertura** y **una actualización con migración de Room 1 a 2**. Los dos tipos de compilación, Debug y Release con minificación, finalizaron correctamente.

## Pruebas de integración

- **Migración.** Se abrió la versión 1 con R02 al 20 % y se instaló la versión 2 conservando los datos. Al abrir con HTTP 503, la nueva versión recuperó la flota y el valor del 20 %. La hora de la versión anterior no se inventó.
- **Transición de estado.** La secuencia normal → vacía → normal registró 3, 0 y 3 robots en los estados de éxito. El ViewModel leyó el resultado confirmado en Room antes de publicar el éxito.
- **Última sincronización.** Una consulta vacía exitosa a las 19:42:57 conservó su hora y su condición de vacía después de cerrar el proceso, reabrir con un error HTTP 503 y recibir el aviso del fallo.

## Comportamiento observado

| Archivo en escenarios | Resultado comprobado |
| --- | --- |
| normal.json | Tres robots. El filtro Críticos dejó R02 y R03. La búsqueda parcial por nombre e ID ignoró mayúsculas. Sin coincidencias se mostró un mensaje específico. |
| low_battery.json | R01 bajó al 10 % y entró en Críticos. Se vieron los tres robots sin volver a seleccionar el filtro. |
| recovered.json | R03 dejó de estar en ERROR y salió del filtro. Quedaron R01 y R02. |
| threshold.json | R02 con 20 % quedó fuera de Críticos. Se habilitó su botón y se registró un POST aceptado. Solo R03 siguió en Críticos. |
| working.json | R01 con 65 % en WORKING quedó bloqueado. Las acciones directas sobre WORKING, ERROR, batería baja e ID inexistente tampoco iniciaron solicitudes. |
| stale.json | La telemetría de 60 s bloqueó a R01 aunque estaba IDLE y tenía batería. La pantalla indicó que debía actualizarse. |
| custom.json | Se leyó el sector Recepcion del JSON. Se verificó también una variante temporal con un único robot X07 y un caso inválido con batería de 101 %. |
| empty.json | El 200 vacío reemplazó la flota en Room. Se mostró la confirmación de flota vacía. |
| http_error.json | El 503 conservó los datos existentes. Tras una flota vacía se informó el fallo y se conservó la última confirmación de vacío. |
| timeout.json | El timeout de consulta conservó la última flota incluyendo las marcas de tiempo. Tras un 200 vacío el mensaje conservó ese antecedente. |
| operation_rejected.json | Un POST para R01 mostró el rechazo explícito del gateway. |
| operation_timeout.json | La app pasó de solicitud en curso a resultado desconocido. La respuesta siguió disponible al volver de segundo plano, rotar y recuperar la comunicación. |
| operator_mock.json | La pantalla identificó al operador de laboratorio demo. Al seleccionar PUBLIC también se obtuvo Leanne Graham (Bret) por HTTPS. Ambas consultas fueron independientes de la flota. |

## Comprobaciones por requisito

1. **Arquitectura.** MainActivity conecta el ViewModel con RobotRoute. La UI observa el StateFlow con collectAsStateWithLifecycle y comunica acciones. MonitorViewModel inicia la carga y administra el estado. RobotRepository encapsula Retrofit, Room y el directorio. La UI usa el modelo de dominio Robot. Los DTO y las entidades quedan en la capa de datos. Logcat registró un solo GET desde la apertura hasta terminar de rotar y buscar. Cada actualización manual aportó un GET. Los archivos del mock y los 13 JSON originales quedaron intactos.
2. **Persistencia.** Se comprobó el indicador de carga con el botón deshabilitado. En una base Room temporal se provocó un fallo al insertar R02 después de borrar la flota e insertar R01. La transacción revirtió todas las escrituras y se recuperó la lista anterior completa. En la aplicación instalada, un cambio de proceso conservó R02 al 20 % ante 503 y otro conservó R02 al 15 % ante timeout.
3. **Filtro.** La rotación horizontal y la vuelta a vertical mantuvieron el ViewModel y el filtro. Se verificó el criterio ERROR o batería inferior a 20 % con búsqueda vacía, y por separado la combinación de filtro y búsqueda. La pantalla presentó estado y batería.
4. **Solicitudes.** El botón y la acción validan el estado, el nivel de batería, la antigüedad y la solicitud pendiente por ID. La prueba de doble toque más llamadas directas simultáneas produjo un único POST por cada uno de R01 y R02. La pantalla distinguió aceptación sin confirmación de ejecución, rechazo y resultado desconocido. Se verificó el vencimiento automático de X07 sin otro GET. La prueba JVM comprobó exactamente 30.000 ms permitidos, 30.001 ms bloqueados y 19 % bloqueado.

En los dos ensayos de operaciones se cerró el proceso con ADB. En el primero ya se había mostrado el resultado desconocido. En el segundo se inició el cierre 550 ms después del toque, antes de los 1.800 ms de respuesta del interceptor. En ambos casos apareció un solo GET y ningún POST en el nuevo proceso. El tercer ensayo probó la persistencia de una flota vacía. Al finalizar, el script retiró el JSON temporal y reabrió la app con la configuración original.

## Evidencias y reproducción

- [Informe con 21 capturas de la versión integrada](../EVIDENCIAS.pdf) y [prueba de migración](migracion.txt).
- [Resultado del ejecutor de Android](emulador.txt) y [Logcat filtrado por el proceso de pruebas](logcat.txt).
- [Pantallas leídas por UI Automator, identificadores de proceso y llamadas al reabrir](procesos.txt).
- [Resultados de JUnit en JVM](unitarias.xml).
- [Instrucciones para repetir las pruebas](../GUIA.md) y [código de las pruebas instrumentadas](../app/src/androidTest/java/ar/edu/dai/robotmonitor/MonitorEmulatorTest.kt).

La ejecución cubrió el APK Debug en este emulador. La variante Release se compiló sin firma y no se instaló. No se probaron otros dispositivos. El operador público depende de la conectividad. Las operaciones corresponden al gateway simulado del examen.
