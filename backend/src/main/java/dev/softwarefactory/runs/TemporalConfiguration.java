package dev.softwarefactory.runs;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
import io.temporal.api.enums.v1.WorkflowIdReusePolicy;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import io.temporal.worker.WorkerOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name="factory.temporal.enabled", havingValue="true", matchIfMissing=true)
public class TemporalConfiguration {
    @Bean(destroyMethod="shutdown")
    WorkflowServiceStubs temporalService(@Value("${factory.temporal.target:localhost:7233}") String target) {
        return WorkflowServiceStubs.newServiceStubs(WorkflowServiceStubsOptions.newBuilder().setTarget(target).build());
    }

    @Bean
    WorkflowClient temporalClient(WorkflowServiceStubs service,
            @Value("${factory.temporal.namespace:default}") String namespace) {
        return WorkflowClient.newInstance(service, WorkflowClientOptions.newBuilder().setNamespace(namespace).build());
    }

    @Bean(initMethod="start", destroyMethod="shutdown")
    WorkerFactory temporalWorkerFactory(WorkflowClient client, GenerationActivitiesImpl activities,
            @Value("${factory.temporal.task-queue:software-factory}") String taskQueue,
            @Value("${factory.temporal.max-concurrent-activities:2}") int maxActivities) {
        WorkerFactory factory=WorkerFactory.newInstance(client);
        Worker worker=factory.newWorker(taskQueue, generationWorkerOptions(maxActivities));
        worker.registerWorkflowImplementationTypes(GenerationWorkflowImpl.class);
        worker.registerActivitiesImplementations(activities);
        return factory;
    }

    @Bean
    GenerationWorkflowStarter temporalStarter(WorkflowClient client,
            @Value("${factory.temporal.task-queue:software-factory}") String taskQueue) {
        return (workflowId, input) -> {
            GenerationWorkflow workflow=client.newWorkflowStub(GenerationWorkflow.class,
                    WorkflowOptions.newBuilder().setWorkflowId(workflowId).setTaskQueue(taskQueue)
                            .setWorkflowIdReusePolicy(WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE).build());
            try { WorkflowClient.start(workflow::run, input); }
            catch (WorkflowExecutionAlreadyStarted alreadyStarted) { /* idempotent retry for the same snapshot */ }
        };
    }

    static WorkerOptions generationWorkerOptions(int maxActivities) {
        if (maxActivities < 1) throw new IllegalArgumentException("Activity capacity must be at least one.");
        return WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(maxActivities).build();
    }
}
