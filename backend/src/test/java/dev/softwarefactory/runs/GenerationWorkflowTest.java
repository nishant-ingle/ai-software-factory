package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.WorkflowInput;
import dev.softwarefactory.runs.RunContracts.QualityDecisionResult;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import io.temporal.failure.ApplicationFailure;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.worker.Worker;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class GenerationWorkflowTest {
    private static final String QUEUE = "factory-workflow-test";

    @Test
    void runsStagesInOrderRetriesAndRepairsOwnedFailures() throws Exception {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-success").build());

            workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 2));

            assertEquals(List.of(Stage.PREFLIGHT, Stage.PLAN, Stage.PLAN, Stage.TEST_AUTHORING, Stage.WORKSPACE_SETUP, Stage.BACKEND, Stage.FRONTEND,
                    Stage.QUALITY, Stage.BACKEND, Stage.QUALITY), activities.executed);
            assertEquals(2, activities.planCalls.get(), "the transient plan error must retry once");
            assertTrue(activities.repairContextSeen);
            assertEquals(List.of("1:BACKEND:RUNNING", "1:BACKEND:COMPLETED"), activities.repairs);
            assertEquals(List.of("1:REPAIR_REQUIRED", "2:ACCEPTED"), activities.decisions);
            assertEquals("Book update returns 500", activities.repairCriterion);
            assertEquals("COMPLETED", workflow.progress().status());
            WorkflowReplayer.replayWorkflowExecution(
                    env.getWorkflowExecutionHistory(WorkflowStub.fromTyped(workflow).getExecution()),
                    GenerationWorkflowImpl.class);
        } finally {
            env.close();
        }
    }

    @Test
    void boundedActivityRetryExhaustionMarksRunFailed() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.failPlanAlways=true;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-retry-exhaustion").build());

            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1)));

            assertEquals(2, activities.planCalls.get());
            assertEquals(Stage.PLAN, activities.failedAt);
            assertEquals("FAILED", workflow.progress().status());
        } finally {
            env.close();
        }
    }

    @Test
    void notDeliverablePreflightStopsBeforePlanningAndMarksRunWithoutBuildFailure() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.rejectPreflight=true;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-not-deliverable").build());

            workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1));

            assertEquals(List.of(Stage.PREFLIGHT), activities.executed);
            assertEquals(0, activities.planCalls.get());
            assertEquals("NOT_DELIVERABLE", workflow.progress().status());
            assertEquals(Stage.PREFLIGHT, activities.rejectedAt);
            assertTrue(activities.failureSummary == null, "A capability rejection is not a generation failure.");
        } finally { env.close(); }
    }

    @Test
    void startRunActivityFailureIsRecordedAsTerminalFailure() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.failStartRun=true;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-start-run-failure").build());

            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1)));

            assertEquals("FAILED", workflow.progress().status());
            assertTrue(activities.failureSummary.contains("run initialization failed"));
            assertEquals(null, activities.failedAt, "Initialization fails before a stage is active.");
            assertTrue(activities.executed.isEmpty());
        } finally {
            env.close();
        }
    }

    @Test
    void nonRetryableMissingStageHandlerHasAnActionableFailureSummary() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.failPlanMessage="Stage PLAN is not configured yet. Register its owning GenerationStageHandler.";
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-missing-handler").build());

            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1)));

            assertTrue(activities.failureSummary.contains("not configured"));
            assertEquals(1, activities.planCalls.get(), "non-retryable configuration failures must not retry");
            assertEquals("FAILED", workflow.progress().status());
        } finally {
            env.close();
        }
    }

    @Test
    void workerRunsTwoDifferentWorkflowActivitiesConcurrently() throws Exception {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            ConcurrentActivities activities=new ConcurrentActivities();
            Worker worker=env.newWorker(QUEUE, TemporalConfiguration.generationWorkerOptions(2));
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            List<GenerationWorkflow> workflows = new ArrayList<>();
            for (int index = 1; index <= 3; index++) {
                GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                        WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("capacity-run-" + index).build());
                workflows.add(workflow);
                WorkflowClient.start(workflow::run, new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 1, 0));
            }
            assertTrue(activities.twoPlansActive.await(5, TimeUnit.SECONDS));
            assertEquals(2, activities.planCalls.get(), "the third run should wait while both worker slots are occupied");
            activities.releasePlans.countDown();

            workflows.forEach(workflow -> WorkflowStub.fromTyped(workflow).getResult(Void.class));

            assertEquals(2, activities.maxActive.get());
            assertEquals(3, activities.planCalls.get(), "the queued run should start when a slot is freed");
        } finally {
            env.close();
        }
    }

    @Test
    void qualityRepairLoopStopsAtConfiguredLimit() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.failQualityAlways=true;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-repair-limit").build());

            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1)));

            assertEquals(2, activities.qualityCalls);
            assertEquals(1, activities.backendRepairCalls);
            assertEquals(Stage.QUALITY, activities.failedAt);
            assertEquals("FAILED", workflow.progress().status());
            assertEquals(List.of("1:BACKEND:RUNNING", "1:BACKEND:COMPLETED"), activities.repairs);
            assertEquals(List.of("1:REPAIR_REQUIRED", "2:REPAIR_LIMIT_REACHED"), activities.decisions);
        } finally {
            env.close();
        }
    }

    @Test
    void routesFrontendFailureToFrontendAgentAndRerunsQuality() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.qualityOwner="FRONTEND";
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-frontend-repair").build());
            workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1));
            assertEquals(List.of(Stage.PREFLIGHT, Stage.PLAN, Stage.PLAN, Stage.TEST_AUTHORING, Stage.WORKSPACE_SETUP, Stage.BACKEND, Stage.FRONTEND,
                    Stage.QUALITY, Stage.FRONTEND, Stage.QUALITY), activities.executed);
            assertEquals(List.of("1:FRONTEND:RUNNING", "1:FRONTEND:COMPLETED"), activities.repairs);
            assertEquals(List.of("1:REPAIR_REQUIRED", "2:ACCEPTED"), activities.decisions);
            assertTrue(activities.frontendRepairContextSeen);
            assertEquals("Book update returns 500", activities.repairCriterion);
            assertEquals("COMPLETED", workflow.progress().status());
        } finally { env.close(); }
    }

    @Test
    void recordsFailedRepairActivityAndStopsWithoutAnotherQualityPass() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.qualityOwner="FRONTEND";
            activities.failFrontendRepair=true;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-failed-repair").build());
            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 1)));
            assertEquals(List.of("1:FRONTEND:RUNNING", "1:FRONTEND:FAILED"), activities.repairs);
            assertEquals(List.of("1:REPAIR_REQUIRED"), activities.decisions);
            assertEquals(1, activities.qualityCalls, "A failed repair must not trigger an acceptance recheck.");
        } finally { env.close(); }
    }

    @Test
    void persistsReviewRequiredDecisionForUnassignedFailureWithoutChoosingAnAgent() {
        TestWorkflowEnvironment env=TestWorkflowEnvironment.newInstance();
        try {
            RecordingActivities activities=new RecordingActivities();
            activities.qualityOwner=null;
            Worker worker=env.newWorker(QUEUE);
            worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
            worker.registerActivitiesImplementations(activities);
            env.start();
            GenerationWorkflow workflow=env.getWorkflowClient().newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setTaskQueue(QUEUE).setWorkflowId("test-unassigned-quality").build());
            assertThrows(RuntimeException.class, () -> workflow.run(new WorkflowInput(UUID.randomUUID(), UUID.randomUUID(), 1, 2, 2)));
            assertEquals(List.of("1:REVIEW_REQUIRED"), activities.decisions);
            assertTrue(activities.repairs.isEmpty());
            assertEquals(1, activities.qualityCalls);
        } finally { env.close(); }
    }

    private static class RecordingActivities implements GenerationActivities {
        final List<Stage> executed=new ArrayList<>();
        final List<String> repairs=new ArrayList<>();
        final List<String> decisions=new ArrayList<>();
        final AtomicInteger planCalls=new AtomicInteger();
        int qualityCalls;
        int backendRepairCalls;
        boolean failPlanAlways;
        boolean failStartRun;
        String failPlanMessage;
        boolean failQualityAlways;
        boolean repairContextSeen;
        boolean frontendRepairContextSeen;
        boolean failFrontendRepair;
        boolean rejectPreflight;
        String failureSummary;
        String repairCriterion;
        String qualityOwner="BACKEND";
        Stage failedAt;
        Stage rejectedAt;

        @Override public void startRun(UUID runId) {
            if (failStartRun) throw ApplicationFailure.newNonRetryableFailure("run initialization failed", "RunStartFailure");
        }
        @Override public void startStage(UUID runId, Stage stage, int attempt) {}
        @Override public StageResult executeStage(UUID runId, Stage stage, int attempt, StageResult repairContext) {
            executed.add(stage);
            if (stage == Stage.PREFLIGHT && rejectPreflight)
                return new StageResult(false, "Unsupported capability detected.", null, "unsupported", StageDisposition.NOT_DELIVERABLE);
            if (stage == Stage.FRONTEND && attempt > 1) {
                frontendRepairContextSeen = repairContext != null;
                if (repairContext != null) repairCriterion = repairContext.failedCriterion();
                if (failFrontendRepair) throw ApplicationFailure.newNonRetryableFailure("frontend repair failed", "RepairFailure");
            }
            int calls = stage == Stage.PLAN ? planCalls.incrementAndGet() : 0;
            if (stage == Stage.PLAN && failPlanMessage != null)
                throw ApplicationFailure.newNonRetryableFailure(failPlanMessage, "StageNotConfigured");
            if (stage == Stage.PLAN && (failPlanAlways || calls == 1))
                throw ApplicationFailure.newFailure("temporary model timeout", "Transient");
            if (stage == Stage.BACKEND && attempt > 1) {
                backendRepairCalls++;
                repairContextSeen=repairContext != null;
                if (repairContext != null) repairCriterion=repairContext.failedCriterion();
            }
            if (stage == Stage.QUALITY && (++qualityCalls == 1 || failQualityAlways)) {
                failedAt=stage;
                return new StageResult(false, "Backend acceptance failed", qualityOwner, "Book update returns 500");
            }
            return new StageResult(true, "Stage passed", null, null);
        }
        @Override public void finishStage(UUID runId, Stage stage, int attempt, StageResult result) {}
        @Override public void recordRepair(UUID runId, int repairNumber, String owner, String status, String failedCriterion, String failureSummary, String outcomeSummary) { repairs.add(repairNumber + ":" + owner + ":" + status); }
        @Override public void recordQualityDecision(UUID runId, int qualityAttempt, QualityDecisionResult decision) { decisions.add(qualityAttempt + ":" + decision.decision()); }
        @Override public void finishRun(UUID runId) {}
        @Override public void markNotDeliverable(UUID runId, String safeSummary) { rejectedAt=Stage.PREFLIGHT; }
        @Override public void failRun(UUID runId, Stage stage, String safeSummary) { failedAt=stage; failureSummary=safeSummary; }
    }

    private static class ConcurrentActivities implements GenerationActivities {
        final AtomicInteger active=new AtomicInteger();
        final AtomicInteger maxActive=new AtomicInteger();
        final AtomicInteger planCalls=new AtomicInteger();
        final CountDownLatch twoPlansActive=new CountDownLatch(2);
        final CountDownLatch releasePlans=new CountDownLatch(1);
        @Override public void startRun(UUID runId) {}
        @Override public void startStage(UUID runId, Stage stage, int attempt) {}
        @Override public StageResult executeStage(UUID runId, Stage stage, int attempt, StageResult repairContext) {
            if (stage == Stage.PLAN) {
                planCalls.incrementAndGet();
                int running=active.incrementAndGet();
                maxActive.accumulateAndGet(running, Math::max);
                twoPlansActive.countDown();
                try {
                    if (!releasePlans.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test did not release the reserved activity slots.");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                } finally { active.decrementAndGet(); }
            }
            return new StageResult(true, "ok", null, null);
        }
        @Override public void finishStage(UUID runId, Stage stage, int attempt, StageResult result) {}
        @Override public void recordRepair(UUID runId, int repairNumber, String owner, String status, String failedCriterion, String failureSummary, String outcomeSummary) {}
        @Override public void recordQualityDecision(UUID runId, int qualityAttempt, QualityDecisionResult decision) {}
        @Override public void finishRun(UUID runId) {}
        @Override public void markNotDeliverable(UUID runId, String safeSummary) {}
        @Override public void failRun(UUID runId, Stage stage, String safeSummary) {}
    }

}
