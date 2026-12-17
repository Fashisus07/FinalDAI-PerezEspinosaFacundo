package ar.edu.dai.robotmonitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import ar.edu.dai.robotmonitor.data.RobotRepository
import ar.edu.dai.robotmonitor.domain.FleetRules
import ar.edu.dai.robotmonitor.domain.Operation
import ar.edu.dai.robotmonitor.domain.OperatorInfo
import ar.edu.dai.robotmonitor.domain.Robot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

enum class Sync { LOADING, SUCCESS, FAILED }

sealed interface OperatorState {
    object Idle : OperatorState
    object Loading : OperatorState
    data class Loaded(val info: OperatorInfo) : OperatorState
    data class Failed(val reason: String) : OperatorState
}

data class MonitorState(
    val fleet: List<Robot>? = null,
    val sync: Sync = Sync.LOADING,
    val query: String = "",
    val criticalOnly: Boolean = false,
    val lastSuccessAt: Long? = null,
    val error: String? = null,
    val operations: Map<String, Operation> = emptyMap(),
    val operator: OperatorState = OperatorState.Idle,
    val now: Long = System.currentTimeMillis()
) {
    val visible get() = fleet.orEmpty().filter {
        (!criticalOnly || FleetRules.isCritical(it)) &&
            (query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true))
    }

    val summary get() = when {
        fleet == null || sync == Sync.LOADING -> "Consultando flota…"
        sync == Sync.FAILED && fleet.isNotEmpty() -> "Falló la consulta. Mostrando datos guardados."
        sync == Sync.FAILED && lastSuccessAt != null -> "Falló la consulta. Última flota confirmada vacía."
        sync == Sync.FAILED -> "Falló la consulta. Sin robots almacenados."
        fleet.isEmpty() -> "Flota vacía confirmada."
        visible.isEmpty() -> "Sin coincidencias para los filtros."
        else -> "Mostrando ${visible.size} de ${fleet.size} robots"
    }
}

class MonitorViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val repository = RobotRepository.get(app)
    private val model = MutableStateFlow(MonitorState(
        query = saved["query"] ?: "",
        criticalOnly = saved["criticalOnly"] ?: false
    ))
    val state = model.asStateFlow()

    init {
        viewModelScope.launch {
            repository.snapshots.collect { snapshot ->
                model.update { it.copy(fleet = snapshot.robots, lastSuccessAt = snapshot.lastSuccessAt) }
            }
        }
        viewModelScope.launch {
            model.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { active ->
                while (active && isActive) {
                    model.update { it.copy(now = System.currentTimeMillis()) }
                    delay(1000)
                }
            }
        }
        load()
    }

    fun search(query: String) {
        saved["query"] = query
        model.update { it.copy(query = query) }
    }

    fun filter(criticalOnly: Boolean) {
        saved["criticalOnly"] = criticalOnly
        model.update { it.copy(criticalOnly = criticalOnly) }
    }

    fun refresh() {
        if (model.value.sync != Sync.LOADING) load()
    }

    private fun load() {
        model.update { it.copy(sync = Sync.LOADING, error = null) }
        viewModelScope.launch {
            try {
                repository.refresh()
                // Publicar el éxito y la lectura posterior al commit en el mismo estado.
                val current = repository.snapshots.first()
                model.update { it.copy(sync = Sync.SUCCESS, fleet = current.robots,
                    lastSuccessAt = current.lastSuccessAt, now = System.currentTimeMillis()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.update { it.copy(sync = Sync.FAILED, error = describe(e)) }
            }
        }
    }

    fun operator() {
        if (model.value.operator is OperatorState.Loading) return
        model.update { it.copy(operator = OperatorState.Loading) }
        viewModelScope.launch {
            val result = try {
                OperatorState.Loaded(repository.consultarOperador())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                OperatorState.Failed(describe(e))
            }
            model.update { it.copy(operator = result) }
        }
    }

    fun request(id: String) {
        val before = model.value
        val robot = before.fleet?.find { it.id == id } ?: return
        val now = System.currentTimeMillis()
        val pending = before.operations[id] is Operation.Pending
        if (FleetRules.blockReason(robot, now, pending) != null) {
            model.update { it.copy(now = now) }
            return
        }
        // Reservar el ID en el hilo principal antes de la primera suspensión.
        setOperation(id, Operation.Pending)
        viewModelScope.launch {
            val result = try {
                repository.request(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Operation.Unknown(describe(e))
            }
            setOperation(id, result)
        }
    }

    private fun setOperation(id: String, result: Operation) = model.update {
        it.copy(operations = it.operations + (id to result))
    }

    private fun describe(e: Exception): String = when (e) {
        is HttpException -> "Error HTTP ${e.code()}"
        is SocketTimeoutException -> "Tiempo de espera agotado"
        is IOException -> if (e.message?.contains("mock_config") == true) "Configuración del mock inválida"
            else "Falla de comunicación"
        else -> "Error inesperado"
    }
}
