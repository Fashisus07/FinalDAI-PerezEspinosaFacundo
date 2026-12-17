package ar.edu.dai.robotmonitor.domain

/** Modelo de dominio: lo que la UI y las reglas conocen de un robot. */
data class Robot(
    val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long // epoch ms de la muestra
) {
    fun ageSeconds(now: Long): Long = ((now - updatedAt) / 1000L).coerceAtLeast(0)
}

data class OperatorInfo(val origin: String, val name: String, val username: String)
data class Fleet(val robots: List<Robot>, val lastSuccessAt: Long?)

sealed interface Operation {
    object Pending : Operation
    data class Accepted(val detail: String) : Operation
    data class Rejected(val detail: String) : Operation
    data class Unknown(val cause: String) : Operation
    data class Blocked(val reason: String) : Operation
}

/** Reglas puras (sin Android): se usan para habilitar el botón y al procesar la acción. */
object FleetRules {
    const val MIN_BATTERY = 20
    const val MAX_TELEMETRY_AGE_MS = 30_000L

    /** Crítico: estado ERROR o batería estrictamente menor a 20 %. */
    fun isCritical(robot: Robot): Boolean = robot.status == "ERROR" || robot.battery < MIN_BATTERY

    /**
     * Devuelve el motivo por el que NO se puede solicitar una operación, o null si se puede.
     * Deben cumplirse a la vez: IDLE, batería >= 20 %, telemetría <= 30 s y nada en curso.
     */
    fun blockReason(robot: Robot, now: Long, requestInFlight: Boolean = false): String? {
        val ageMs = now - robot.updatedAt
        return when {
            requestInFlight -> "Ya hay una solicitud en curso para ${robot.id}."
            robot.status != "IDLE" -> "Se requiere estado IDLE."
            robot.battery < MIN_BATTERY -> "Batería insuficiente. Mínimo $MIN_BATTERY %."
            ageMs > MAX_TELEMETRY_AGE_MS ->
                "Telemetría vencida. Actualizá la flota."
            else -> null
        }
    }
}
