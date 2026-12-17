# Robot Operations Monitor

Final práctico de Desarrollo de Aplicaciones I. Aplicación Android para consultar una flota, identificar robots críticos y solicitar operaciones simuladas. El proyecto utiliza Kotlin, Jetpack Compose, MVVM, Retrofit y Room.

## Abrir y ejecutar

1. Extraer el ZIP y abrir la carpeta que contiene `settings.gradle.kts` en Android Studio.
2. Usar el Gradle Wrapper incluido y un JDK compatible con Gradle 8.7 y AGP 8.5.2. El proyecto compila para Java 17 con Android SDK 34. Se verificó localmente con JBR 21. Kotlin 1.9.24, Compose Compiler 1.5.14 y Room 2.6.1.
3. Sincronizar Gradle y ejecutar `app` en un dispositivo o emulador Android API 26 o superior. Para la primera sincronización se necesita acceso a las dependencias si no están en la caché.
4. La primera consulta es automática. Con la configuración inicial se muestran Atlas, Nexo y Orion. Elegir **Críticos** para ver Nexo y Orion. Volver a **Todos** y tocar **Actualizar flota** antes de solicitar una operación si la telemetría venció.

En Windows con el proyecto dentro de OneDrive, la salida de compilación se dirige a `<GRADLE_USER_HOME>/robot-monitor/<id>/app` para evitar bloqueos de los DEX. Fuera de OneDrive se usa `app/build`. No se requieren rutas específicas de una computadora.

## Recorrido del proyecto

- [Consigna original](CONSIGNA.md) y [guía para demostrar cada requisito](GUIA.md).
- [Informe visual](EVIDENCIAS.pdf) y [resultados de las pruebas](pruebas/RESULTADOS.md).
- [Código Kotlin](app/src/main/java/ar/edu/dai/robotmonitor) y [escenarios originales](escenarios).

## Fuentes de datos

- **Flota y operaciones:** cliente Retrofit con interceptor OkHttp local. `GET /robots` y `POST /robots/{id}/operations` producen JSON y errores reproducibles. La URL `https://robot-exam.invalid/` es nominal; nunca se abre una conexión real. No hay servidor ni robot físico. El archivo `mock_config.json` selecciona los escenarios para las próximas llamadas.
- **Directorio ficticio de operadores:** `GET https://jsonplaceholder.typicode.com/users/1`, consulta pública por HTTPS (443), sin token. Muestra nombre y usuario. No se envían datos de flota ni credenciales. El cliente público es independiente del interceptor local y tiene un timeout total configurado de 8 segundos. No es autenticación ni autorización.
- **GET alternativo local:** mismo contrato `OperatorApi`, respuesta local controlada a `/users/1`. Permite probar el caso sin Internet. El origen se muestra explícitamente al obtener una respuesta; no hay fallback automático que oculte un error real. Los contadores GET/POST de flota no incluyen las consultas de directorio.

El GET público es complementario; las cuatro consignas se pueden resolver íntegramente sin conexión después del build. Si la red del aula falla, configurar `operatorSource` en `MOCK`. Las dependencias deben estar cacheadas por separado de la conectividad en ejecución.

## Configurar el mock sin interfaz de pruebas

El archivo por defecto es `app/src/main/assets/mock_config.json`. Para cambiarlo en el código, editarlo y volver a ejecutar la app. No se requiere cambiar Kotlin ni Gradle. El mock lee la configuración en cada consulta; la copia privada `files/mock_config.json`, si existe, tiene prioridad sobre el asset. Esto permite modificar un escenario sin recompilar, reiniciar, rotar ni borrar Room.

```json
{
  "fetchMode": "NORMAL",
  "operationMode": "ACCEPTED",
  "operatorSource": "PUBLIC"
}
```

`fetchMode`: NORMAL, LOW_BATTERY, RECOVERED, THRESHOLD, WORKING, EMPTY, HTTP_ERROR, TIMEOUT, STALE o CUSTOM. `operationMode`: ACCEPTED, REJECTED, TIMEOUT. `operatorSource`: PUBLIC o MOCK. Los valores son sensibles a mayúsculas. En CUSTOM, `robots` es una lista de objetos con `id`, `name`, `sector`, `battery`, `status`, `ageSeconds`; ver `escenarios/custom.json`. `ageSeconds` es relativo al momento de la consulta, no un timestamp absoluto. Los datos inválidos producen un error, nunca se reemplazan silenciosamente por el escenario normal. Los presets conservan las flotas de los exámenes.
