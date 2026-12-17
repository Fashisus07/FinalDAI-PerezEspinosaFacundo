package ar.edu.dai.robotmonitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ar.edu.dai.robotmonitor.domain.FleetRules
import ar.edu.dai.robotmonitor.domain.Operation
import ar.edu.dai.robotmonitor.domain.Robot
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Ink = Color(0xFF10363F)
private val Teal = Color(0xFF006961)
private val Mint = Color(0xFFB3F1DD)
private val Muted = Color(0xFF46616A)
private val Alert = Color(0xFFAA3024)
private val SoftRed = Color(0xFFFFE6E0)
private val Background = Color(0xFFF1F6F6)

@Composable
fun RobotRoute(monitor: MonitorViewModel) {
    val state by monitor.state.collectAsStateWithLifecycle()
    MaterialTheme(colorScheme = lightColorScheme(
        primary = Teal, background = Background, onBackground = Ink, onSurface = Ink,
        secondaryContainer = Mint, onSecondaryContainer = Ink, error = Alert
    )) {
        RobotScreen(state, monitor::operator, monitor::search, monitor::filter,
            monitor::refresh, monitor::request)
    }
}

@Composable
private fun RobotScreen(
    state: MonitorState,
    onOperator: () -> Unit,
    onSearch: (String) -> Unit,
    onFilter: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRequest: (String) -> Unit
) {
    Scaffold { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item { Header() }
            item {
                Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                    OperatorRow(state.operator, state.lastSuccessAt, onOperator)
                    OutlinedTextField(state.query, onSearch, Modifier.fillMaxWidth(),
                        label = { Text("Buscar por nombre o ID") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White,
                            unfocusedBorderColor = Color(0xFFABBFBE)))
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(!state.criticalOnly, { onFilter(false) }, { Text("Todos") })
                        FilterChip(state.criticalOnly, { onFilter(true) }, { Text("Críticos") })
                        Spacer(Modifier.weight(1f))
                        Button(onRefresh, enabled = state.sync != Sync.LOADING,
                            contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Actualizar flota") }
                    }
                    if (state.sync == Sync.LOADING) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(state.summary, style = MaterialTheme.typography.titleSmall,
                        color = if (state.sync == Sync.FAILED) Alert else Ink)
                    state.error?.let { Text(it, color = Alert, style = MaterialTheme.typography.bodySmall) }
                }
            }
            items(state.visible, key = { it.id }) { robot ->
                RobotCard(robot, state.now, state.operations[robot.id]) { onRequest(robot.id) }
            }
        }
    }
}

@Composable
private fun Header() {
    Row(Modifier.fillMaxWidth().background(Ink).padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Canvas(Modifier.size(42.dp)) {
            val u = size.width / 42
            drawLine(Mint, Offset(21*u, 6*u), Offset(21*u, 14*u), 3*u)
            drawCircle(Mint, 3*u, Offset(21*u, 5*u))
            drawRoundRect(Mint, Offset(2*u, 12*u), Size(38*u, 27*u), CornerRadius(9*u))
            for (x in listOf(14, 28)) {
                drawLine(Ink, Offset(x*u, 23*u), Offset(x*u, 28*u), 4*u, StrokeCap.Round)
            }
        }
        Column {
            Text("ROBOT OPERATIONS", color = Mint, letterSpacing = 2.sp,
                style = MaterialTheme.typography.labelSmall)
            Text("Monitor de flota", color = Color.White, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun OperatorRow(operator: OperatorState, lastSuccessAt: Long?, onOperator: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onOperator, enabled = operator !is OperatorState.Loading,
            contentPadding = PaddingValues(0.dp)) {
            Text(if (operator is OperatorState.Loading) "Consultando…" else "Consultar operador")
        }
        Spacer(Modifier.weight(1f))
        if (lastSuccessAt != null) {
            val time = remember(lastSuccessAt) {
                Instant.ofEpochMilli(lastSuccessAt).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd/MM HH:mm:ss"))
            }
            Text("Último éxito · $time", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
    when (operator) {
        is OperatorState.Loaded -> with(operator.info) {
            Text("$origin · $name ($username)", style = MaterialTheme.typography.bodyMedium)
        }
        is OperatorState.Failed -> Text("No se pudo consultar el operador. ${operator.reason}.", color = Alert)
        else -> Unit
    }
}

@Composable
private fun RobotCard(robot: Robot, now: Long, result: Operation?, request: () -> Unit) {
    val critical = FleetRules.isCritical(robot)
    val reason = FleetRules.blockReason(robot, now, result is Operation.Pending)
    val accent = if (critical) Alert else Teal
    Card(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${robot.id} · ${robot.name}", Modifier.weight(1f), color = Ink,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (critical) Text("CRÍTICO", Modifier.background(SoftRed, RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp), color = Alert,
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            Text("${robot.sector} · Telemetría de hace ${robot.ageSeconds(now)} s",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Text("${robot.status} · Batería ${robot.battery} %", color = accent, fontWeight = FontWeight.Medium)
            LinearProgressIndicator(progress = { robot.battery / 100f }, color = accent,
                modifier = Modifier.fillMaxWidth(), trackColor = Background)
            Button(request, Modifier.fillMaxWidth(), enabled = reason == null) {
                Text("Solicitar operación")
            }
            if (reason != null && result !is Operation.Pending) {
                Text(reason, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (result != null) OperationResult(result)
        }
    }
}

@Composable
private fun OperationResult(result: Operation) {
    val message = when (result) {
        Operation.Pending -> "Solicitud en curso…"
        is Operation.Accepted -> "${result.detail}. Ejecución sin confirmar."
        is Operation.Rejected -> "${result.detail}."
        is Operation.Blocked -> "Solicitud sin enviar. ${result.reason}"
        is Operation.Unknown -> "Resultado desconocido. ${result.cause}. Verificá el estado antes de volver a solicitar."
    }
    val warning = result !is Operation.Accepted && result !is Operation.Pending
    Text(message, Modifier.fillMaxWidth().background(if (warning) SoftRed else Mint, RoundedCornerShape(10.dp))
        .padding(10.dp), color = if (warning) Alert else Ink, style = MaterialTheme.typography.labelLarge)
}
