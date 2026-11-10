package org.opentripplanner.trakpi.tester

import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.opentripplanner.trakpi.common.PlannerVersion
import org.opentripplanner.trakpi.common.TestsetVersion
import org.opentripplanner.trakpi.tester.spi.RequestFileLoader
import org.opentripplanner.trakpi.tester.spi.ResultsWriter
import org.opentripplanner.trakpi.tester.spi.RunMetadata
import org.opentripplanner.trakpi.tester.spi.RunPhase
import org.opentripplanner.trakpi.tester.spi.TestCaseResult
import org.opentripplanner.trakpi.tester.spi.TravelPlanner
import org.opentripplanner.trakpi.tester.spi.TravelPlannerRequest
import org.opentripplanner.trakpi.tester.spi.TravelPlannerResponse
import org.opentripplanner.trakpi.tester.spi.kpi.Kpi
import org.opentripplanner.trakpi.tester.spi.kpi.RequestResponseKPICalculator
import org.opentripplanner.trakpi.tester.spi.kpi.ResponseKPICalculator

class TesterTest {
    private val run =
        RunMetadata.create(
            version = PlannerVersion("subject"),
            application = "my-planner",
            startedAt = Instant.parse("2026-10-19T05:00:00Z"),
            testsetVersion = TestsetVersion("testset-1"),
        )

    private val files = (1..100).map { TravelPlannerRequest(id = "request-$it", raw = "body-$it") }
    private val fileLoader =
        object : RequestFileLoader {
            override fun loadAll(testsetVersion: TestsetVersion) = files
        }

    /** Answers after a short delay, recording how many calls overlapped; fails the requests in [failing]. */
    private class SlowPlanner(private val failing: Set<String> = emptySet()) : TravelPlanner {
        private val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()

        override fun execute(request: TravelPlannerRequest): TravelPlannerResponse {
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
            try {
                Thread.sleep(5)
                if (request.id in failing) error("planner failed")
                return TravelPlannerResponse(raw = request.id, success = true, method = "trip")
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    /** Records stored request ids in order, and fails if two stores ever overlap. */
    private class RecordingResultsWriter : ResultsWriter {
        private val storing = AtomicInteger()
        val stored = mutableListOf<String>()
        val kpis = HashMap<String, List<Kpi>>()

        /** Each completed phase, with how many results had been stored when it completed. */
        val completed = mutableListOf<Pair<RunPhase, Int>>()

        override fun store(run: RunMetadata, result: TestCaseResult) {
            check(storing.incrementAndGet() == 1) { "stores overlapped" }
            stored += result.requestId
            kpis[result.requestId] = result.kpis
            storing.decrementAndGet()
        }

        override fun completeRun(run: RunMetadata, phase: RunPhase) {
            completed += phase to stored.size
        }
    }

    private fun tester(planner: SlowPlanner, writer: ResultsWriter, concurrency: Int) =
        Tester(run, fileLoader, planner, kpiCalculators = emptyList(), resultsWriter = writer, concurrency = concurrency)

    @Test
    fun `runs requests one at a time and in order by default`() {
        val planner = SlowPlanner()
        val writer = RecordingResultsWriter()

        Tester(run, fileLoader, planner, kpiCalculators = emptyList(), resultsWriter = writer).run()

        assertEquals(1, planner.maxInFlight.get())
        assertEquals(files.map { it.id }, writer.stored)
    }

    @Test
    fun `keeps up to concurrency requests in flight and stores each result once`() {
        val planner = SlowPlanner()
        val writer = RecordingResultsWriter()

        tester(planner, writer, concurrency = 4).run()

        assertTrue(planner.maxInFlight.get() in 2..4, "max in flight was ${planner.maxInFlight.get()}")
        assertEquals(files.map { it.id }.toSet(), writer.stored.toSet())
        assertEquals(files.size, writer.stored.size)
    }

    @Test
    fun `a failing request is skipped without stopping the run`() {
        val planner = SlowPlanner(failing = setOf("request-7", "request-42"))
        val writer = RecordingResultsWriter()

        tester(planner, writer, concurrency = 4).run()

        assertEquals(files.map { it.id }.toSet() - setOf("request-7", "request-42"), writer.stored.toSet())
    }

    @Test
    fun `each calculator receives what it reads, the response alone or the request with it`() {
        val writer = RecordingResultsWriter()
        val responseLength = ResponseKPICalculator { response -> Kpi("responseLength", response.raw.length.toDouble()) }
        val requestMatchesResponse = RequestResponseKPICalculator { request, response ->
            Kpi("requestMatchesResponse", if (request.id == response.raw) 1.0 else 0.0)
        }

        Tester(run, fileLoader, SlowPlanner(), listOf(responseLength, requestMatchesResponse), writer, concurrency = 4).run()

        assertEquals(files.size, writer.kpis.size)
        for ((id, kpis) in writer.kpis) {
            assertEquals(listOf(Kpi("responseLength", id.length.toDouble()), Kpi("requestMatchesResponse", 1.0)), kpis)
        }
    }

    @Test
    fun `completes the test phase once, after every result is stored`() {
        val writer = RecordingResultsWriter()

        tester(SlowPlanner(failing = setOf("request-7")), writer, concurrency = 4).run()

        assertEquals(listOf(RunPhase.TEST to files.size - 1), writer.completed)
    }
}
