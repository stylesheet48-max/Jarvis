package com.jarvis.assistant.automation.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOrchestratorTest {

    @Test
    fun executesAgentsOnlyAfterTheirDependenciesComplete() = runBlocking {
        val executionOrder = mutableListOf<String>()
        val orchestrator = AgentOrchestrator(
            worker = AgentWorker { item, dependencies ->
                executionOrder += item.id
                if (item.id == "review") {
                    assertTrue(dependencies.containsKey("research"))
                    assertTrue(dependencies.containsKey("implement"))
                }
                AgentWorkResult(true, "${item.role} completed")
            },
            approvalGate = AgentApprovalGate { true }
        )
        val report = orchestrator.execute(
            listOf(
                AgentWorkItem("plan", AgentRole.PLANNER, "Break down the goal"),
                AgentWorkItem("research", AgentRole.RESEARCHER, "Research evidence", listOf("plan")),
                AgentWorkItem("implement", AgentRole.CODER, "Implement the approved design", listOf("plan")),
                AgentWorkItem("review", AgentRole.SECURITY_REVIEWER, "Review implementation", listOf("research", "implement")),
                AgentWorkItem("final", AgentRole.SYNTHESIZER, "Summarize", listOf("review"))
            )
        )

        assertTrue(report.success)
        assertEquals(listOf("plan", "research", "implement", "review", "final"), executionOrder)
        assertEquals(5, report.records.size)
        assertEquals("SYNTHESIZER completed", report.finalSummary)
    }

    @Test
    fun rejectsCyclesAndUnknownDependenciesBeforeCallingAgents() = runBlocking {
        var calls = 0
        val orchestrator = AgentOrchestrator(
            worker = AgentWorker { _, _ -> calls++; AgentWorkResult(true, "ok") },
            approvalGate = AgentApprovalGate { true }
        )
        val cycle = orchestrator.execute(
            listOf(
                AgentWorkItem("a", AgentRole.PLANNER, "A", listOf("b")),
                AgentWorkItem("b", AgentRole.REVIEWER, "B", listOf("a"))
            )
        )
        val missing = orchestrator.execute(
            listOf(AgentWorkItem("a", AgentRole.PLANNER, "A", listOf("missing")))
        )

        assertFalse(cycle.success)
        assertFalse(missing.success)
        assertEquals(0, calls)
    }

    @Test
    fun sensitiveStepStopsWhenUserDoesNotApprove() = runBlocking {
        var workerCalls = 0
        val orchestrator = AgentOrchestrator(
            worker = AgentWorker { _, _ -> workerCalls++; AgentWorkResult(true, "done") },
            approvalGate = AgentApprovalGate { false }
        )
        val report = orchestrator.execute(
            listOf(
                AgentWorkItem("plan", AgentRole.PLANNER, "Plan a message"),
                AgentWorkItem("send", AgentRole.CODER, "Send message", listOf("plan"), requiresApproval = true)
            )
        )

        assertFalse(report.success)
        assertEquals(1, workerCalls)
        assertEquals(AgentRunRecord.Status.BLOCKED, report.records.last().status)
    }

    @Test
    fun failedAgentStopsDownstreamExecution() = runBlocking {
        var calls = 0
        val orchestrator = AgentOrchestrator(
            worker = AgentWorker { item, _ ->
                calls++
                AgentWorkResult(item.id != "research", "result")
            },
            approvalGate = AgentApprovalGate { true }
        )
        val report = orchestrator.execute(
            listOf(
                AgentWorkItem("plan", AgentRole.PLANNER, "Plan"),
                AgentWorkItem("research", AgentRole.RESEARCHER, "Research", listOf("plan")),
                AgentWorkItem("final", AgentRole.SYNTHESIZER, "Summarize", listOf("research"))
            )
        )

        assertFalse(report.success)
        assertEquals(2, calls)
        assertEquals(AgentRunRecord.Status.FAILED, report.records.last().status)
    }
}
