package com.jarvis.assistant.automation.agent

/**
 * Deterministic multi-agent orchestration core.
 *
 * Model/provider adapters implement [AgentWorker]. This class owns dependency ordering,
 * approval gates, failure propagation, and the execution record; it never performs device
 * actions itself. Consequential work must be approved by the supplied [AgentApprovalGate].
 */
enum class AgentRole {
    PLANNER,
    RESEARCHER,
    CODER,
    REVIEWER,
    SECURITY_REVIEWER,
    SYNTHESIZER
}

data class AgentWorkItem(
    val id: String,
    val role: AgentRole,
    val instruction: String,
    val dependsOn: List<String> = emptyList(),
    val requiresApproval: Boolean = false
)

data class AgentWorkResult(
    val success: Boolean,
    val summary: String,
    val artifactReferences: List<String> = emptyList()
)

data class AgentRunRecord(
    val item: AgentWorkItem,
    val result: AgentWorkResult?,
    val status: Status,
    val detail: String? = null
) {
    enum class Status { COMPLETED, FAILED, BLOCKED }
}

data class AgentExecutionReport(
    val success: Boolean,
    val records: List<AgentRunRecord>,
    val finalSummary: String?,
    val validationErrors: List<String> = emptyList()
)

fun interface AgentWorker {
    suspend fun execute(
        item: AgentWorkItem,
        dependencyResults: Map<String, AgentWorkResult>
    ): AgentWorkResult
}

fun interface AgentApprovalGate {
    suspend fun requestApproval(item: AgentWorkItem): Boolean
}

class AgentOrchestrator(
    private val worker: AgentWorker,
    private val approvalGate: AgentApprovalGate
) {
    suspend fun execute(plan: List<AgentWorkItem>): AgentExecutionReport {
        val errors = validate(plan)
        if (errors.isNotEmpty()) {
            return AgentExecutionReport(false, emptyList(), null, errors)
        }

        val pending = LinkedHashMap<String, AgentWorkItem>().apply {
            plan.forEach { put(it.id, it) }
        }
        val completed = linkedMapOf<String, AgentWorkResult>()
        val records = mutableListOf<AgentRunRecord>()

        while (pending.isNotEmpty()) {
            val ready = pending.values.filter { item ->
                item.dependsOn.all { dependency -> completed.containsKey(dependency) }
            }
            if (ready.isEmpty()) {
                return AgentExecutionReport(
                    success = false,
                    records = records,
                    finalSummary = null,
                    validationErrors = listOf("No runnable task remains; the dependency graph is blocked.")
                )
            }

            for (item in ready) {
                if (item.requiresApproval && !approvalGate.requestApproval(item)) {
                    records += AgentRunRecord(
                        item = item,
                        result = null,
                        status = AgentRunRecord.Status.BLOCKED,
                        detail = "User approval was not granted."
                    )
                    return AgentExecutionReport(false, records, null)
                }

                val result = try {
                    worker.execute(item, completed.toMap())
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    AgentWorkResult(false, "Agent execution failed: ${error.javaClass.simpleName}")
                }

                if (!result.success) {
                    records += AgentRunRecord(item, result, AgentRunRecord.Status.FAILED)
                    return AgentExecutionReport(false, records, null)
                }

                completed[item.id] = result
                records += AgentRunRecord(item, result, AgentRunRecord.Status.COMPLETED)
                pending.remove(item.id)
            }
        }

        val finalSummary = records.lastOrNull { it.item.role == AgentRole.SYNTHESIZER }
            ?.result?.summary ?: records.lastOrNull()?.result?.summary
        return AgentExecutionReport(true, records, finalSummary)
    }

    fun validate(plan: List<AgentWorkItem>): List<String> {
        val errors = mutableListOf<String>()
        if (plan.isEmpty()) return listOf("The agent plan is empty.")

        val duplicateIds = plan.groupingBy { it.id }.eachCount()
            .filterValues { it > 1 }.keys
        if (duplicateIds.isNotEmpty()) errors += "Duplicate task IDs: ${duplicateIds.joinToString()}"

        val ids = plan.map { it.id }.toSet()
        plan.forEach { item ->
            if (item.id.isBlank()) errors += "A task has a blank ID."
            if (item.instruction.isBlank()) errors += "Task '${item.id}' has a blank instruction."
            item.dependsOn.filter { it !in ids }.forEach {
                errors += "Task '${item.id}' depends on unknown task '$it'."
            }
            if (item.id in item.dependsOn) errors += "Task '${item.id}' depends on itself."
        }
        if (errors.isNotEmpty()) return errors

        val byId = plan.associateBy { it.id }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(id: String): Boolean {
            if (id in visiting) return false
            if (id in visited) return true
            visiting += id
            val acyclic = byId.getValue(id).dependsOn.all { visit(it) }
            visiting -= id
            visited += id
            return acyclic
        }
        if (ids.any { !visit(it) }) errors += "The agent plan contains a dependency cycle."
        return errors
    }
}
