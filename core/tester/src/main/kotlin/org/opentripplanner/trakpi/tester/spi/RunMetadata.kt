package org.opentripplanner.trakpi.tester.spi

import java.time.Instant
import org.opentripplanner.trakpi.common.PlannerVersion
import org.opentripplanner.trakpi.common.TestsetVersion

/**
 * Identifies a single test run. [runId] groups every result of the run together, independently of
 * where the results are stored; it is derived from the [version] and the run's start time so that
 * a run remains recognizable even if directory names are lost.
 *
 * [application] names the planner under test (e.g. "my-planner"). [referenceVersion] is the version treated
 * as the baseline for comparison, [isReferenceVersion] records whether this run's [version] is that
 * baseline, and [testsetVersion] identifies the request set the run exercised. [origin] records how the
 * run was triggered (e.g. "nightly", "manual", "local") so a dashboard can separate, e.g. between scheduled runs
 * and on-off runs, and [label] optionally tags a run as part of a named experiment. These
 * describe the run as a whole but are stored on every result so each row is self-contained.
 */
data class RunMetadata(
    val runId: String,
    val version: PlannerVersion,
    val application: String,
    val referenceVersion: PlannerVersion?,
    val isReferenceVersion: Boolean,
    val testsetVersion: TestsetVersion,
    val startedAt: Instant,
    val origin: String,
    val label: String?,
) {
    companion object {
        /**
         * Builds run metadata for [version] started at [startedAt]. [runId] defaults to a
         * filesystem-safe id derived from the version and start time; pass an explicit one to write a
         * second pass (e.g. a compare) under an earlier test run's id.
         */
        fun create(
            version: PlannerVersion,
            application: String,
            startedAt: Instant,
            testsetVersion: TestsetVersion,
            referenceVersion: PlannerVersion? = null,
            origin: String = "local",
            label: String? = null,
            runId: String? = null,
        ): RunMetadata =
            RunMetadata(
                runId = runId ?: "${version.value}_${startedAt.toString().replace(":", "")}",
                version = version,
                application = application,
                referenceVersion = referenceVersion,
                isReferenceVersion = referenceVersion != null && version == referenceVersion,
                testsetVersion = testsetVersion,
                startedAt = startedAt,
                origin = origin,
                label = label,
            )
    }
}
