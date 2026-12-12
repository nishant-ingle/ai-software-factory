package dev.softwarefactory.testing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentModel;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.PlanningException;
import dev.softwarefactory.testing.TestAuthoringManifest.ApiCheck;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class TestAuthoringAgent {
    private final AgentModel model;
    private final AgentProfileLoader profiles;
    private final ObjectMapper json;
    private final BackendApiContractWriter contracts;

    @Autowired
    public TestAuthoringAgent(AgentModel model, AgentProfileLoader profiles, ObjectMapper json, BackendApiContractWriter contracts) {
        this.model = model;
        this.profiles = profiles;
        this.json = json;
        this.contracts = contracts;
    }

    public TestAuthoringAgent(AgentModel model, AgentProfileLoader profiles, ObjectMapper json) {
        this(model, profiles, json, new BackendApiContractWriter(json));
    }

    public TestAuthoringManifest author(ImplementationPlan plan) {
        return author(plan, contracts.create(plan));
    }

    public TestAuthoringManifest author(ImplementationPlan plan, JsonNode apiContract) {
        if (plan == null || !"1.0".equals(plan.schemaVersion())) {
            throw new TestAuthoringException("Test authoring requires a validated E2B plan with schema version 1.0.", false);
        }
        validateApiContract(plan, apiContract);
        String response;
        try {
            response = model.complete(systemPrompt(profiles.load("tester")),
                    "Validated E2B implementation plan and shared OpenAPI API contract:\n"
                            + json.writeValueAsString(Map.of("implementationPlan", plan, "openApiContract", apiContract)));
        } catch (PlanningException error) {
            throw new TestAuthoringException(error.getMessage(), error.retryable(), error);
        } catch (TestAuthoringException error) {
            throw error;
        } catch (Exception error) {
            throw new TestAuthoringException("Tester agent could not prepare a test suite request.", false, error);
        }

        try {
            TestAuthoringManifest manifest = json.readerFor(TestAuthoringManifest.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(response);
            validateManifest(plan, manifest);
            return manifest;
        } catch (TestAuthoringException error) {
            throw error;
        } catch (JsonProcessingException error) {
            throw new TestAuthoringException("Tester agent returned malformed JSON or a manifest with unknown fields.", false, error);
        } catch (Exception error) {
            throw new TestAuthoringException("Tester agent output could not be validated against manifest schema 1.0.", false, error);
        }
    }

    private String systemPrompt(String profile) {
        return profile + "\n\nTest-authoring rules:\n"
                + "- Work only from the validated plan and its API contract. Do not invent requirements or change acceptance criteria.\n"
                + "- Return exactly one JSON object. Include every field in the schema and no markdown.\n"
                + "- Account for every acceptance criterion exactly once in criteria. Mark it AUTOMATED when a test covers it, or MANUAL with a concise reason when automation is not appropriate.\n"
                + "- Generate real test source files that are expected to be RED before implementation exists. Do not claim to have executed tests.\n"
                + "- For each planned API operation, author a backend integration test and a frontend API test that use the exact method and path. Cover each planned page with a frontend component test. Include at least one end-to-end scenario when the plan has API operations.\n"
                + "- Allowed paths: backend/src/test/java/**/*.java for BACKEND_UNIT or BACKEND_INTEGRATION; frontend/src/**/*.test.js|jsx|ts|tsx for FRONTEND_COMPONENT or FRONTEND_API; e2e/**/*.spec.ts for E2E.\n"
                + "- Do not overwrite or modify application source code. Test files must be self-contained and use ordinary JUnit/Spring Boot Test, Vitest/Testing Library, or Playwright conventions as appropriate.\n"
                + "Output schema: {schemaVersion:'1.0',planSchemaVersion:'1.0',criteria:[{criterionId:string,disposition:'AUTOMATED'|'MANUAL',reason:string}],tests:[{path:string,kind:'BACKEND_UNIT'|'BACKEND_INTEGRATION'|'FRONTEND_COMPONENT'|'FRONTEND_API'|'E2E',criterionIds:string[],pageNames:string[],apiChecks:[{method:string,path:string}],expectedInitialStatus:'RED',contents:string}]}.";
    }

    public void validateManifest(ImplementationPlan plan, TestAuthoringManifest manifest) {
        require(manifest != null && "1.0".equals(manifest.schemaVersion()), "Test manifest schemaVersion must be '1.0'.");
        require("1.0".equals(manifest.planSchemaVersion()), "Test manifest must target plan schema version '1.0'.");
        List<CriterionDisposition> dispositions = required(manifest.criteria(), "criteria");
        Map<String, CriterionDisposition> dispositionById = new HashMap<>();
        for (CriterionDisposition disposition : dispositions) {
            require(disposition != null && nonblank(disposition.criterionId()), "Every criterion disposition needs a criterion id.");
            require(nonblank(disposition.disposition()) && Set.of("AUTOMATED", "MANUAL").contains(disposition.disposition()),
                    "Criterion '" + disposition.criterionId() + "' disposition must be AUTOMATED or MANUAL.");
            require(dispositionById.putIfAbsent(disposition.criterionId(), disposition) == null,
                    "Criterion '" + disposition.criterionId() + "' is listed more than once.");
            if ("MANUAL".equals(disposition.disposition())) {
                require(nonblank(disposition.reason()), "Manual criterion '" + disposition.criterionId() + "' needs a reason.");
            }
        }
        Set<String> planCriteria = plan.acceptanceCriteria().stream().map(ImplementationPlan.AcceptanceCriterion::id)
                .collect(java.util.stream.Collectors.toSet());
        require(dispositionById.keySet().equals(planCriteria), "Test manifest must account for every plan criterion exactly once.");

        List<AuthoredTest> tests = required(manifest.tests(), "tests");
        require(!tests.isEmpty(), "Test authoring must produce at least one test file.");
        Set<String> paths = new HashSet<>();
        Map<String, Integer> automatedCoverage = new HashMap<>();
        Set<String> backendApiChecks = new HashSet<>();
        Set<String> frontendApiChecks = new HashSet<>();
        Set<String> frontendPages = new HashSet<>();
        boolean hasEndToEnd = false;
        int totalCharacters = 0;
        for (AuthoredTest test : tests) {
            require(test != null && nonblank(test.path()) && nonblank(test.kind()) && nonblank(test.contents()),
                    "Every authored test needs a path, kind, and source contents.");
            validateTestPath(test);
            validateTestSource(test);
            require(paths.add(test.path()), "Test manifest contains duplicate path '" + test.path() + "'.");
            require("RED".equals(test.expectedInitialStatus()), "Every generated test must be marked with expected initial status RED.");
            require(test.contents().length() <= 200_000, "Authored test file is too large: " + test.path());
            totalCharacters += test.contents().length();
            require(totalCharacters <= 1_000_000, "Authored test suite exceeds the 1 MB limit.");
            List<String> criterionIds = required(test.criterionIds(), "criterionIds for " + test.path());
            require(!criterionIds.isEmpty(), "Test '" + test.path() + "' must map to at least one acceptance criterion.");
            for (String id : criterionIds) {
                CriterionDisposition disposition = dispositionById.get(id);
                require(disposition != null, "Test '" + test.path() + "' references unknown criterion '" + id + "'.");
                require("AUTOMATED".equals(disposition.disposition()), "Test '" + test.path() + "' references a criterion marked MANUAL.");
                automatedCoverage.merge(id, 1, Integer::sum);
            }
            List<String> pageNames = required(test.pageNames(), "pageNames for " + test.path());
            Set<String> knownPages = plan.pages().stream().map(ImplementationPlan.Page::name).collect(java.util.stream.Collectors.toSet());
            for (String page : pageNames) require(knownPages.contains(page), "Test '" + test.path() + "' references unplanned page '" + page + "'.");
            if ("FRONTEND_COMPONENT".equals(test.kind())) frontendPages.addAll(pageNames);

            List<ApiCheck> checks = required(test.apiChecks(), "apiChecks for " + test.path());
            for (ApiCheck check : checks) {
                require(check != null && nonblank(check.method()) && nonblank(check.path()), "Every API check needs a method and path.");
                boolean known = plan.apiOperations().stream().anyMatch(operation -> operation.method().equalsIgnoreCase(check.method())
                        && operation.path().equals(check.path()));
                require(known, "Test '" + test.path() + "' references an API operation outside the validated contract: "
                        + check.method() + " " + check.path() + ".");
                require(test.contents().contains(check.path()), "Test '" + test.path() + "' declares an API check without using its path in source.");
                String key = check.method().toUpperCase(Locale.ROOT) + " " + check.path();
                if ("BACKEND_INTEGRATION".equals(test.kind())) backendApiChecks.add(key);
                if ("FRONTEND_API".equals(test.kind())) frontendApiChecks.add(key);
            }
            if ("E2E".equals(test.kind())) hasEndToEnd = true;
        }
        for (CriterionDisposition disposition : dispositions) {
            if ("AUTOMATED".equals(disposition.disposition())) {
                require(automatedCoverage.containsKey(disposition.criterionId()),
                        "Automated criterion '" + disposition.criterionId() + "' has no linked test.");
            }
        }
        for (ImplementationPlan.ApiOperation operation : plan.apiOperations()) {
            String key = operation.method().toUpperCase(Locale.ROOT) + " " + operation.path();
            require(backendApiChecks.contains(key), "Planned API operation '" + key + "' has no backend integration test.");
            require(frontendApiChecks.contains(key), "Planned API operation '" + key + "' has no frontend API test.");
        }
        for (ImplementationPlan.Page page : plan.pages()) {
            require(frontendPages.contains(page.name()), "Planned page '" + page.name() + "' has no frontend component test.");
        }
        if (!plan.apiOperations().isEmpty()) require(hasEndToEnd, "A plan with API operations needs at least one end-to-end test scenario.");
    }

    public void validateApiContract(ImplementationPlan plan, JsonNode apiContract) {
        if (plan == null || !"1.0".equals(plan.schemaVersion()) || apiContract == null || !apiContract.isObject()
                || !contracts.create(plan).equals(apiContract)) {
            throw new TestAuthoringException("Test authoring requires the shared OpenAPI contract generated from the validated plan.", false);
        }
    }

    private void validateTestPath(AuthoredTest test) {
        String value = test.path();
        require(!value.startsWith("/") && !value.contains("\\") && !value.contains(":") && !value.contains("..")
                        && !value.contains("\u0000"), "Test path must be a safe workspace-relative path: " + value);
        String kind = test.kind();
        boolean valid = switch (kind) {
            case "BACKEND_UNIT", "BACKEND_INTEGRATION" -> value.startsWith("backend/src/test/java/") && value.endsWith("Test.java");
            case "FRONTEND_COMPONENT", "FRONTEND_API" -> value.startsWith("frontend/src/")
                    && value.matches(".*\\.(test|spec)\\.(js|jsx|ts|tsx)$");
            case "E2E" -> value.startsWith("e2e/") && value.endsWith(".spec.ts");
            default -> false;
        };
        require(valid, "Test path '" + value + "' is not allowed for test kind '" + kind + "'.");
    }

    private void validateTestSource(AuthoredTest test) {
        String source = test.contents();
        boolean hasTest = switch (test.kind()) {
            case "BACKEND_UNIT", "BACKEND_INTEGRATION" -> source.matches("(?s).*@(?:[\\w$]+\\.)*Test\\b.*");
            case "FRONTEND_COMPONENT", "FRONTEND_API", "E2E" -> source.matches("(?s).*\\b(?:it|test)\\s*\\(.*");
            default -> false;
        };
        require(hasTest, "Test file '" + test.path() + "' must contain at least one test case.");
    }

    private <T> List<T> required(List<T> value, String name) {
        require(value != null, "Test manifest is missing " + name + ".");
        return value;
    }

    private boolean nonblank(String value) {
        return value != null && !value.isBlank();
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new TestAuthoringException(message, false);
    }
}
