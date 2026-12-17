package ar.edu.dai.robotmonitor

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.domain.Operation
import ar.edu.dai.robotmonitor.ui.MonitorViewModel
import ar.edu.dai.robotmonitor.ui.OperatorState
import ar.edu.dai.robotmonitor.ui.Sync
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.mock.MockSettings
import ar.edu.dai.robotmonitor.remote.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** Pruebas sobre MainActivity y Room reales. El único insumo externo es el JSON del laboratorio. */
class MonitorEmulatorTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val config = File(instrument.targetContext.filesDir, "mock_config.json")
    private val original = if (config.exists()) config.readBytes() else null
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var vm: MonitorViewModel
    private val state get() = vm.state.value
    private var offset = 0

    private fun calls(): List<String> {
        val fd = instrument.uiAutomation.executeShellCommand(
            "logcat -d --pid=${Process.myPid()} -s RobotMock:I"
        )
        return ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().useLines { lines ->
            lines.filter { "GET /robots " in it || "POST /robots/" in it }.drop(offset).toList()
        }
    }

    private fun verifyCalls(gets: Int, posts: Int) {
        val entries = calls()
        assertEquals(entries.toString(), gets, entries.count { "GET /robots " in it })
        assertEquals(entries.toString(), posts, entries.count { "POST /robots/" in it })
    }

    private fun scenario(name: String) {
        config.writeBytes(instrument.context.assets.open("$name.json").use { it.readBytes() })
        Log.i("MonitorTest", name)
    }

    private fun screen(text: String) = ui.onNodeWithText(text)
    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("evidencias") != "true") return
        ui.waitForIdle()
        val dir = File(instrument.targetContext.filesDir, "evidencias").apply { mkdirs() }
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    private fun button(index: Int = 0) = ui.onAllNodesWithText("Solicitar operación")[index]
    private fun until(condition: () -> Boolean) = ui.waitUntil(12_000, condition)

    private fun launch(name: String = "normal") {
        offset = calls().size
        scenario(name)
        activity = ActivityScenario.launch(MainActivity::class.java)
        activity.onActivity { vm = ViewModelProvider(it)[MonitorViewModel::class.java] }
        until { state.sync == Sync.SUCCESS && state.fleet?.size == 3 }
        screen("Mostrando 3 de 3 robots").assertIsDisplayed()
    }

    private fun refresh(name: String) {
        scenario(name)
        screen("Actualizar flota").performClick()
        until { state.sync != Sync.LOADING }
    }

    private fun ids(vararg expected: String) {
        until { state.visible.map { it.id } == expected.toList() }
        screen("Mostrando ${expected.size} de 3 robots").assertIsDisplayed()
    }

    private fun rotate(landscape: Boolean) {
        activity.onActivity {
            it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE
            else Configuration.ORIENTATION_PORTRAIT
        until { instrument.targetContext.resources.configuration.orientation == orientation }
        activity.onActivity { assertSame(vm, ViewModelProvider(it)[MonitorViewModel::class.java]) }
    }

    @After fun close() {
        try {
            if (::activity.isInitialized) activity.close()
        } finally {
            if (original == null) config.delete() else config.writeBytes(original)
        }
    }

    @Test fun filtroBusquedaRotacionYRecomposicion() {
        launch()
        screen("IDLE · Batería 65 %").assertIsDisplayed()
        screen("IDLE · Batería 15 %").assertIsDisplayed()
        capture("normal")
        screen("Críticos").performClick()
        ids("R02", "R03")
        screen("ERROR · Batería 80 %").assertIsDisplayed()
        rotate(true)
        assertTrue(state.criticalOnly)
        capture("rotacion")
        rotate(false)
        ids("R02", "R03")
        capture("criticos")
        val search = ui.onNode(hasSetTextAction())
        search.performTextReplacement("nEx")
        ids("R02")
        screen("R02 · Nexo").assertIsDisplayed()
        search.performTextReplacement("r03")
        ids("R03")
        screen("R03 · Orion").assertIsDisplayed()
        search.performTextReplacement("Atlas")
        screen("Sin coincidencias para los filtros.").assertIsDisplayed()
        search.performTextClearance()
        ids("R02", "R03")
        verifyCalls(1, 0)
        refresh("low_battery")
        ids("R01", "R02", "R03")
        screen("IDLE · Batería 10 %").assertIsDisplayed()
        capture("low_battery")
        refresh("recovered")
        ids("R01", "R02")
        capture("recovered")
        refresh("threshold")
        ids("R03")
        capture("threshold")
        screen("Todos").performClick()
        ids("R01", "R02", "R03")
        screen("IDLE · Batería 20 %").assertIsDisplayed()
        button(1).assertIsEnabled().performClick()
        until { state.operations["R02"] is Operation.Accepted }
        capture("umbral")
        verifyCalls(4, 1)
        assertTrue(calls().last().contains("POST /robots/R02/operations"))
    }

    @Test fun vacioErroresYReemplazo() {
        launch("custom")
        assertEquals("Recepcion", state.fleet!!.first().sector)
        capture("custom")
        val cached = state.fleet
        for (name in listOf("http_error", "timeout")) {
            refresh(name)
            screen("Falló la consulta. Mostrando datos guardados.").assertIsDisplayed()
            assertEquals(cached, state.fleet)
            capture(name)
        }
        refresh("empty")
        until { state.fleet?.isEmpty() == true }
        screen("Flota vacía confirmada.").assertIsDisplayed()
        screen("R01 · Atlas").assertDoesNotExist()
        capture("empty")
        for (name in listOf("timeout", "http_error")) {
            refresh(name)
            screen("Falló la consulta. Última flota confirmada vacía.").assertIsDisplayed()
            capture("empty_$name")
        }
        val dao = RobotDatabase.get(instrument.targetContext).robotDao()
        assertTrue(runBlocking { dao.observarFlota().first() }.all { it.robot == null && it.lastSuccessAt != null })
        refresh("normal")
        ids("R01", "R02", "R03")
        verifyCalls(7, 0)
    }

    @Test fun bloqueosEnPantallaYEnAccion() {
        launch("working")
        screen("WORKING · Batería 65 %").assertIsDisplayed()
        button().assertIsNotEnabled()
        button(1).assertIsNotEnabled()
        screen("Batería insuficiente. Mínimo 20 %.").assertIsDisplayed()
        capture("working")
        ui.runOnIdle { listOf("R01", "R02", "R03", "inexistente").forEach(vm::request) }
        assertTrue(state.operations.isEmpty())
        screen("Críticos").performClick()
        ids("R02", "R03")
        button(1).assertIsNotEnabled()
        screen("Se requiere estado IDLE.").assertIsDisplayed()
        screen("Todos").performClick()
        refresh("stale")
        until { state.fleet?.first()?.status == "IDLE" }
        screen("Telemetría vencida. Actualizá la flota.").assertIsDisplayed()
        capture("stale")
        button().assertIsNotEnabled()
        ui.runOnIdle { vm.request("R01") }
        assertTrue(state.operations.isEmpty())
        verifyCalls(2, 0)
    }

    @Test fun solicitudesPorIdSinDuplicar() {
        launch("threshold")
        button().performTouchInput { doubleClick() }
        button().assertIsNotEnabled()
        screen("Solicitud en curso…").assertIsDisplayed()
        ui.runOnIdle {
            vm.request("R01")
            vm.request("R02")
            vm.request("R02")
            assertEquals(mapOf("R01" to Operation.Pending, "R02" to Operation.Pending), state.operations)
        }
        rotate(true)
        rotate(false)
        until { state.operations.values.all { it is Operation.Accepted } }
        ui.onAllNodesWithText("Solicitud aceptada por el gateway. Ejecución sin confirmar.").assertCountEquals(2)
        capture("aceptada")
        verifyCalls(1, 2)
        assertEquals(1, calls().count { "POST /robots/R01/" in it })
        assertEquals(1, calls().count { "POST /robots/R02/" in it })
    }

    @Test fun rechazoTimeoutSegundoPlanoYRecuperacion() {
        launch("operation_rejected")
        button().performClick()
        screen("Solicitud en curso…").assertIsDisplayed()
        capture("pendiente")
        until { state.operations["R01"] is Operation.Rejected }
        screen("Solicitud rechazada por el gateway.").assertIsDisplayed()
        capture("operation_rejected")
        refresh("operation_timeout")
        button().performClick()
        screen("Solicitud en curso…").assertIsDisplayed()
        activity.moveToState(Lifecycle.State.CREATED)
        until { state.operations["R01"] is Operation.Unknown }
        activity.moveToState(Lifecycle.State.RESUMED)
        val message = "Resultado desconocido. Tiempo de espera agotado. Verificá el estado antes de volver a solicitar."
        screen(message).assertIsDisplayed()
        capture("operation_timeout")
        rotate(true)
        rotate(false)
        refresh("normal")
        screen(message).assertIsDisplayed()
        button().assertIsEnabled()
        verifyCalls(3, 2)
    }

    @Test fun directorioIndependiente() {
        launch("operator_mock")
        screen("Consultar operador").performClick()
        until { state.operator !is OperatorState.Loading }
        screen("Mock local · Operador de laboratorio (demo)").assertIsDisplayed()
        capture("operator_mock")
        scenario("normal")
        screen("Consultar operador").performClick()
        until { state.operator !is OperatorState.Loading }
        Log.i("MonitorTest", state.operator.toString())
        capture("operator_public")
        when (val result = state.operator) {
            is OperatorState.Loaded -> {
                assertEquals("HTTPS público", result.info.origin)
                ui.onNodeWithText("HTTPS público · ", substring = true).assertIsDisplayed()
            }
            is OperatorState.Failed -> ui.onNodeWithText("No se pudo consultar", substring = true).assertIsDisplayed()
            else -> fail("La consulta debe finalizar")
        }
        verifyCalls(1, 0)
    }

    @Test fun vencimientoEnVivoYConfiguracionInvalida() {
        launch()
        scenario("custom")
        val json = JSONObject(config.readText())
        val robot = json.getJSONArray("robots").getJSONObject(0)
            .put("id", "X07").put("name", "Luna").put("battery", 20).put("ageSeconds", 25)
        json.put("robots", JSONArray().put(robot))
        config.writeText(json.toString())
        screen("Actualizar flota").performClick()
        until { state.fleet?.singleOrNull()?.id == "X07" }
        screen("X07 · Luna").assertIsDisplayed()
        screen("R01 · Atlas").assertDoesNotExist()
        button().assertIsEnabled()
        val timestamp = state.fleet!!.single().updatedAt
        until { state.now - timestamp > 30_000 }
        button().assertIsNotEnabled()
        screen("Telemetría vencida. Actualizá la flota.").assertIsDisplayed()
        ui.runOnIdle { vm.request("X07") }
        assertTrue(state.operations.isEmpty())
        verifyCalls(2, 0)
        robot.put("battery", 101)
        config.writeText(json.toString())
        screen("Actualizar flota").performClick()
        until { state.sync == Sync.FAILED }
        screen("Falló la consulta. Mostrando datos guardados.").assertIsDisplayed()
        assertEquals(timestamp, state.fleet!!.single().updatedAt)
    }

    @Test fun rollbackDeRoomSiFallaLaSegundaInsercion() = runBlocking {
        // La falla solo existe en esta base en memoria. El cliente y su interceptor son los del proyecto.
        val context = instrument.targetContext
        val db = Room.inMemoryDatabaseBuilder(context, RobotDatabase::class.java).build()
        try {
            val repo = RobotRepository(db, ApiClient(MockSettings(context)))
            scenario("threshold")
            repo.refresh()
            val previous = repo.snapshots.first()
            assertEquals(20, previous.robots[1].battery)
            db.openHelper.writableDatabase.execSQL(
                """CREATE TRIGGER fail_second BEFORE INSERT ON robots WHEN NEW.id = 'R02'
                   BEGIN SELECT RAISE(ABORT, 'fallo controlado'); END"""
            )
            scenario("low_battery")
            val failure = runCatching { repo.refresh() }.exceptionOrNull()
            assertTrue(failure.toString(), failure?.message?.contains("fallo controlado") == true)
            assertEquals(previous, repo.snapshots.first())
        } finally {
            db.close()
        }
    }

    @Test fun cargaYPublicacionDelResultadoDeRoom() {
        launch()
        val transitions = mutableListOf<Pair<Sync, Int>>()
        val observer = vm.state.onEach { transitions.add(it.sync to it.fleet.orEmpty().size) }
            .launchIn(CoroutineScope(Dispatchers.Main.immediate))
        try {
            scenario("empty")
            screen("Actualizar flota").performClick()
            screen("Consultando flota…").assertIsDisplayed()
            screen("Actualizar flota").assertIsNotEnabled()
            until { state.sync == Sync.SUCCESS && state.fleet?.size == 0 }
            refresh("normal")
            ids("R01", "R02", "R03")
            verifyCalls(3, 0)
            val results = ui.runOnIdle { transitions.toList() }
            Log.i("MonitorTest", results.toString())
            val completed = results.zipWithNext().filter {
                it.first.first == Sync.LOADING && it.second.first == Sync.SUCCESS
            }
            assertEquals(results.toString(), listOf(0, 3), completed.map { it.second.second })
        } finally {
            observer.cancel()
        }
    }
}

