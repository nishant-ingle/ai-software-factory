package dev.softwarefactory.testing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentModel;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.PlanningException;
import dev.softwarefactory.testing.TestAuthoringManifest.ApiCheck;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class TestAuthoringAgent {
    private static final int MAX_CORRECTION_ATTEMPTS = 4;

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
        String baseSystem;
        String baseUser;
        try {
            baseSystem = systemPrompt(profiles.load("tester"));
            baseUser = "Validated E2B implementation plan and shared OpenAPI API contract:\n"
                    + json.writeValueAsString(Map.of("implementationPlan", plan, "openApiContract", apiContract));
        } catch (TestAuthoringException error) {
            throw error;
        } catch (Exception error) {
            throw new TestAuthoringException("Tester agent could not prepare a test suite request.", false, error);
        }

        String response = null;
        TestAuthoringException validationFailure = null;
        for (int attempt = 0; attempt <= MAX_CORRECTION_ATTEMPTS; attempt++) {
            String system = attempt == 0 ? baseSystem : correctionSystem(baseSystem, validationFailure);
            String user = attempt == 0 ? baseUser : correctionUser(baseUser, response, validationFailure);
            try {
                response = model.complete(system, user);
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
                return completeManifest(plan, manifest);
            } catch (TestAuthoringException error) {
                validationFailure = error;
            } catch (JsonProcessingException error) {
                validationFailure = new TestAuthoringException(
                        "Tester agent returned malformed JSON or a manifest with unknown fields.", false, error);
            } catch (Exception error) {
                validationFailure = new TestAuthoringException(
                        "Tester agent output could not be validated against manifest schema 1.0.", false, error);
            }
        }
        if (validationFailure == null || !validationFailure.getMessage().contains("malformed JSON or a manifest with unknown fields")) {
            throw new TestAuthoringException("Tester agent could not produce a valid manifest after "
                    + MAX_CORRECTION_ATTEMPTS + " correction attempts: "
                    + (validationFailure == null ? "unknown validation failure" : validationFailure.getMessage()),
                    validationFailure != null && validationFailure.retryable(), validationFailure);
        }
        try {
            // A malformed model response should not block the rest of the factory. Build a
            // conservative suite from the validated plan and contract after correction attempts
            // are exhausted; mapped checks are automated and unmapped criteria stay manual.
            List<CriterionDisposition> dispositions = plan.acceptanceCriteria().stream()
                    .map(criterion -> new CriterionDisposition(criterion.id(), "MANUAL",
                            "No generated test was mapped to this requirement; human review is required."))
                    .toList();
            return completeManifest(plan, new TestAuthoringManifest("1.0", "1.0", dispositions, List.of()));
        } catch (Exception fallbackFailure) {
            fallbackFailure.addSuppressed(validationFailure);
            throw new TestAuthoringException("Tester agent could not produce a valid manifest after "
                    + MAX_CORRECTION_ATTEMPTS + " correction attempts or build a plan-derived fallback: "
                    + validationFailure.getMessage(), false, fallbackFailure);
        }
    }

    private TestAuthoringManifest completeManifest(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        manifest = normalizeFrontendTestExtensions(manifest);
        manifest = ensureUniquePaths(manifest);
        manifest = normalizeDuplicateFrontendSourcePrefix(manifest);
        manifest = normalizeBackendTestPaths(manifest);
        manifest = normalizeApiChecks(plan, manifest);
        manifest = normalizeFrontendApiTests(plan, manifest);
        manifest = inferComponentPageNames(plan, manifest);
        manifest = normalizeBackendTestHarness(plan, manifest);
        manifest = normalizeFrontendComponentTests(plan, manifest);
        manifest = ensureFrontendComponentCoverage(plan, manifest);
        manifest = ensureFrontendApiCoverage(plan, manifest);
        manifest = ensureUiEndToEndCoverage(plan, manifest);
        manifest = normalizeVitestImports(manifest);
        manifest = reconcileCriteria(plan, manifest);
        manifest = completeMappedCriteriaCoverage(plan, manifest);
        validateManifest(plan, manifest);
        return manifest;
    }

    private String correctionSystem(String baseSystem, TestAuthoringException failure) {
        String targetedGuidance = failure == null ? "" : switch (failure.getMessage()) {
            case String message when message.contains("has no linked test") -> " For a missing screen criterion, "
                    + "link its exact criterion ID to a FRONTEND_COMPONENT test and set pageNames to the exact page name from the plan. "
                    + "For an API criterion, link it to a test whose apiChecks contains that exact operation. ";
            case String message when message.contains("no frontend API test") -> " Add or correct a FRONTEND_API test for that exact method/path; "
                    + "declare the exact method and route template in apiChecks, and include a concrete test case in contents. ";
            case String message when message.contains("no backend integration test") -> " Add or correct a BACKEND_INTEGRATION test for that exact method/path; "
                    + "declare the exact method and route template in apiChecks, and include a concrete @Test case in contents. ";
            case String message when message.contains("no frontend component test") -> " Add or correct a FRONTEND_COMPONENT test for that exact planned page; "
                    + "copy the exact page name into pageNames and include a concrete UI assertion. ";
            default -> "";
        };
        return baseSystem + "\n\nCorrection pass: the previous test manifest failed validation. Correct every reported issue "
                + "against the supplied plan and API contract. In particular, include each plan acceptance criterion exactly once "
                + "in criteria, link every AUTOMATED criterion ID from that list to at least one test's criterionIds, "
                + "ensure every test path is unique, and preserve complete API, page, and test coverage. " + targetedGuidance
                + "Each apiChecks method and path must exactly match a planned API operation. Tests may exercise an imported/shared API client "
                + "without repeating the route literal in the test source. When renaming a Java test file, rename its top-level test class "
                + "to match the filename. "
                + "Return a complete corrected JSON object only.";
    }

    private String correctionUser(String baseUser, String previousResponse, TestAuthoringException failure) {
        return baseUser + "\n\nPrevious invalid test manifest:\n" + previousResponse
                + "\n\nValidation issue to fix:\n" + failure.getMessage()
                + "\nReturn a corrected complete manifest. Do not explain the correction.";
    }

    private String systemPrompt(String profile) {
        return profile + "\n\nTest-authoring rules:\n"
                + "- Work only from the validated plan and its API contract. Do not invent requirements or change acceptance criteria.\n"
                + "- Return exactly one JSON object. Include every field in the schema and no markdown.\n"
                + "- Account for every acceptance criterion exactly once in criteria. Mark it AUTOMATED when a test covers it, or MANUAL with a concise reason when automation is not appropriate.\n"
                + "- Every AUTOMATED criterion must appear in criterionIds on at least one test; link each screen criterion to its matching FRONTEND_COMPONENT test using the exact page name and criterion ID from the plan, and link each API criterion to a test that declares the matching operation in apiChecks.\n"
                + "- Every test file must contain a concrete test case. A describe-only suite is not a test; use @Test/@ParameterizedTest for JUnit or it(...)/test(...) including it.each/test.each for Vitest and Playwright.\n"
                + "- Generate real test source files that are expected to be RED before implementation exists. Do not claim to have executed tests.\n"
                + "- The factory derives executable BACKEND_INTEGRATION and FRONTEND_API contract tests from the validated plan; for explicitly read-only search/selector pages it verifies the collection GET and preloaded records without inventing write journeys. Do not author BACKEND_INTEGRATION or FRONTEND_API files. For EACH planned page, author a FRONTEND_COMPONENT test whose pageNames contains that exact page name and whose criterionIds contains its mapped screen criterion ID.\n"
                + "- Author feature-level E2E tests in e2e/**/*.spec.ts that use Playwright against the running generated app. Cover every user-visible feature with a realistic happy path, a relevant negative path (invalid, missing, duplicate, or boundary input where applicable), and at least one complex happy path that combines related actions, entities, or screens. Link each E2E case to the exact acceptance-criterion IDs it verifies. Do not substitute API-only tests for browser journeys, and do not claim a feature is covered when the browser test does not exercise it.\n"
                + "- Test planned screens through the stable frontend/src/App.jsx entry point. Do not assume there are separate component modules named after screens; the CRUD workspace may render all planned screens from shared components. Assert the visible planned screen heading.\n"
                + "- Use accessible role queries with the exact planned screen name in FRONTEND_COMPONENT tests (for example, getAllByRole('heading', { name: 'Books', exact: true })). Avoid broad getByText regular expressions; app titles and navigation labels can repeat the same text.\n"
                + "- If a planned screen uses Three.js/WebGL, unit tests should mock the renderer or test its accessible fallback and selection/clear state in jsdom; do not initialize a real WebGL context in Vitest. The real animated canvas is verified in a browser E2E test.\n"
                + "- The generated frontend uses the shared frontend/src/api.js client with fetch and no axios dependency. FRONTEND_API tests must import and call its named apiRequest function and stub fetch with vi.stubGlobal; do not import axios, project-specific API modules, or use Jest mocks.\n"
                + "- Generated backend tests run against the factory's Spring Boot entry point `generated.app.GeneratedApplication`. Use `@SpringBootTest(classes = generated.app.GeneratedApplication.class)` with `@AutoConfigureMockMvc` when testing HTTP endpoints, and exercise the real API with valid JSON derived from the plan. Do not use a bare `@WebMvcTest` or placeholder request bodies.\n"
                + "- Allowed paths: backend/src/test/java/**/*.java for BACKEND_UNIT or BACKEND_INTEGRATION; frontend/src/**/*.test.js|jsx|ts|tsx for FRONTEND_COMPONENT or FRONTEND_API. If a JavaScript test contains JSX, use a .test.jsx extension; Vite cannot parse JSX in .js files. Use e2e/**/*.spec.ts for E2E.\n"
                + "- Do not overwrite or modify application source code. Test files must be self-contained and use ordinary JUnit/Spring Boot Test, Vitest/Testing Library, or Playwright conventions as appropriate.\n"
                + "Output schema: {schemaVersion:'1.0',planSchemaVersion:'1.0',criteria:[{criterionId:string,disposition:'AUTOMATED'|'MANUAL',reason:string}],tests:[{path:string,kind:'BACKEND_UNIT'|'BACKEND_INTEGRATION'|'FRONTEND_COMPONENT'|'FRONTEND_API'|'E2E',criterionIds:string[],pageNames:string[],apiChecks:[{method:string,path:string}],expectedInitialStatus:'RED',contents:string}]}.";
    }

    private TestAuthoringManifest normalizeFrontendTestExtensions(TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !Set.of("FRONTEND_COMPONENT", "FRONTEND_API").contains(test.kind())
                    || test.path() == null || !test.path().matches(".*\\.(test|spec)\\.js")
                    || !containsJsx(test.contents())) {
                tests.add(test);
                continue;
            }
            String path = test.path().replaceFirst("\\.js$", ".jsx");
            tests.add(new AuthoredTest(path, test.kind(), test.criterionIds(), test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), test.contents()));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private TestAuthoringManifest normalizeDuplicateFrontendSourcePrefix(TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        Pattern importPattern = Pattern.compile("(\\bfrom\\s*['\"])(\\.{1,2}/[^'\"]+)(['\"])");
        Path frontendSource = Path.of("frontend", "src");
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !Set.of("FRONTEND_COMPONENT", "FRONTEND_API").contains(test.kind())
                    || test.contents() == null || test.path() == null || !test.path().startsWith("frontend/src/")) {
                tests.add(test);
                continue;
            }
            Path parent = Path.of(test.path()).getParent();
            Matcher imports = importPattern.matcher(test.contents());
            StringBuffer source = new StringBuffer();
            while (imports.find()) {
                String specifier = imports.group(2);
                Path resolved = parent.resolve(specifier).normalize();
                Path accidentalSourceRoot = frontendSource.resolve("src");
                if (!resolved.startsWith(accidentalSourceRoot) || resolved.getNameCount() <= accidentalSourceRoot.getNameCount()) {
                    imports.appendReplacement(source, Matcher.quoteReplacement(imports.group()));
                    continue;
                }
                Path correctedTarget = frontendSource.resolve(
                        resolved.subpath(accidentalSourceRoot.getNameCount(), resolved.getNameCount()));
                String corrected = parent.relativize(correctedTarget).toString().replace('\\', '/');
                imports.appendReplacement(source, Matcher.quoteReplacement(imports.group(1) + corrected + imports.group(3)));
            }
            imports.appendTail(source);
            tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), source.toString()));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private boolean containsJsx(String source) {
        return source != null && (source.contains("<>") || source.contains("</>")
                || Pattern.compile("</?[A-Za-z][A-Za-z0-9_.:-]*(?:\\s|/?>)").matcher(source).find());
    }

    private TestAuthoringManifest normalizeVitestImports(TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        Pattern importPattern = Pattern.compile("import\\s*\\{([^}]*)}\\s*from\\s*['\\\"]vitest['\\\"]");
        Pattern globalPattern = Pattern.compile("\\b(describe|it|test|expect|vi|beforeEach|afterEach|beforeAll|afterAll)\\b");
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !Set.of("FRONTEND_COMPONENT", "FRONTEND_API").contains(test.kind()) || test.contents() == null) {
                tests.add(test);
                continue;
            }
            Matcher existing = importPattern.matcher(test.contents());
            Set<String> imported = new LinkedHashSet<>();
            boolean hasVitestImport = existing.find();
            if (hasVitestImport) for (String name : existing.group(1).split(",")) imported.add(name.trim());
            Set<String> used = new LinkedHashSet<>();
            Matcher globals = globalPattern.matcher(test.contents());
            while (globals.find()) used.add(globals.group(1));
            used.removeAll(imported);
            if (used.isEmpty()) {
                tests.add(test);
                continue;
            }
            Set<String> allImported = new LinkedHashSet<>(imported);
            allImported.addAll(used);
            String importLine = "import { " + String.join(", ", allImported) + " } from 'vitest';";
            String contents = hasVitestImport
                    ? test.contents().substring(0, existing.start()) + importLine + test.contents().substring(existing.end())
                    : importLine + "\n" + test.contents();
            tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), contents));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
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
            case "BACKEND_UNIT", "BACKEND_INTEGRATION" -> source.matches(
                    "(?s).*@(?:[\\w$]+\\.)*(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b.*");
            case "FRONTEND_COMPONENT", "FRONTEND_API", "E2E" -> source.matches("(?s).*\\b(?:it|test)(?:\\.[\\w$]+)*\\s*\\(.*");
            default -> false;
        };
        require(hasTest, "Test file '" + test.path()
                + "' must contain at least one concrete @Test, @ParameterizedTest, it(...), or test(...) case; a describe-only suite is insufficient.");
    }

    private TestAuthoringManifest ensureUniquePaths(TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        Set<String> used = new HashSet<>();
        Map<String, Integer> nextSuffix = new HashMap<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !nonblank(test.path()) || used.add(test.path())) {
                tests.add(test);
                continue;
            }
            int suffix = nextSuffix.getOrDefault(test.path(), 2);
            String candidate;
            do {
                candidate = uniquePath(test.path(), suffix++);
            } while (used.contains(candidate));
            nextSuffix.put(test.path(), suffix);
            used.add(candidate);
            String contents = test.contents();
            if (test.path().endsWith(".java") && contents != null) {
                String className = fileStem(candidate);
                Matcher classDeclaration = Pattern.compile("\\b(class\\s+)[A-Za-z_$][A-Za-z0-9_$]*\\b").matcher(contents);
                if (classDeclaration.find()) {
                    contents = classDeclaration.replaceFirst(Matcher.quoteReplacement(classDeclaration.group(1) + className));
                }
            }
            tests.add(new AuthoredTest(candidate, test.kind(), test.criterionIds(), test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), contents));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private TestAuthoringManifest normalizeBackendTestHarness(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null) return manifest;
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !Set.of("BACKEND_UNIT", "BACKEND_INTEGRATION").contains(test.kind())) continue;
            validateTestPath(test);
        }
        List<AuthoredTest> generated = new BackendIntegrationTestWriter(json).create(plan, manifest.tests());
        Set<String> generatedPaths = generated.stream().map(AuthoredTest::path).collect(java.util.stream.Collectors.toSet());
        List<AuthoredTest> tests = new ArrayList<>();
        boolean inserted = false;
        for (AuthoredTest test : manifest.tests()) {
            if (test != null && "BACKEND_INTEGRATION".equals(test.kind())) {
                if (!inserted) {
                    tests.addAll(generated);
                    inserted = true;
                }
            } else if (test == null || (!isUnsupportedSpringContextTest(test) && !generatedPaths.contains(test.path()))) {
                tests.add(test);
            }
        }
        if (!inserted) tests.addAll(generated);
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private boolean isUnsupportedSpringContextTest(AuthoredTest test) {
        if (!Set.of("BACKEND_UNIT", "BACKEND_INTEGRATION").contains(test.kind()) || test.contents() == null) return false;
        if (!Pattern.compile("\\b(?:class|record)\\s+[A-Za-z_$][A-Za-z0-9_$]*").matcher(test.contents()).find()) return true;
        if (Pattern.compile("(?i)\\b(?:not implemented|todo|placeholder)\\b").matcher(test.contents()).find()) return true;
        if (test.contents().contains("WebMvcTest")) return true;
        if (!"BACKEND_UNIT".equals(test.kind())) return false;
        // HTTP/controller checks belong to the factory-derived contract integration suite. Treating
        // them as model-authored unit tests leads to brittle tests with missing imports or a
        // mismatched Spring test harness before implementation has even started.
        if (Pattern.compile("(?i)\\bmockmvc\\b|\\bAutoConfigureMockMvc\\b").matcher(test.contents()).find()) return true;
        Matcher springBootTest = Pattern.compile("@SpringBootTest\\b(?:\\s*\\(([^)]*)\\))?").matcher(test.contents());
        if (!springBootTest.find()) return false;
        String arguments = springBootTest.group(1);
        return arguments == null || !arguments.matches("(?s).*\\bclasses\\s*=\\s*generated\\.app\\.GeneratedApplication\\.class.*");
    }

    private TestAuthoringManifest normalizeBackendTestPaths(TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        Set<String> usedPaths = new HashSet<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !Set.of("BACKEND_UNIT", "BACKEND_INTEGRATION").contains(test.kind())
                    || test.path() == null || !test.path().startsWith("backend/src/test/java/")
                    || !test.path().endsWith(".java") || test.path().endsWith("Test.java")
                    || test.path().contains("..") || test.path().contains("\\") || test.path().contains(":")) {
                tests.add(test);
                if (test != null && nonblank(test.path())) usedPaths.add(test.path());
                continue;
            }
            String originalPath = test.path();
            String filename = originalPath.substring(originalPath.lastIndexOf('/') + 1);
            String stem = filename.substring(0, filename.length() - ".java".length());
            String testStem = stem.endsWith("Tests") ? stem.substring(0, stem.length() - 1)
                    : stem.endsWith("Test") ? stem : stem + "Test";
            String path = originalPath.substring(0, originalPath.lastIndexOf('/') + 1) + testStem + ".java";
            for (int suffix = 2; usedPaths.contains(path); suffix++) path = uniquePath(path, suffix);
            usedPaths.add(path);
            String contents = test.contents();
            Matcher classDeclaration = Pattern.compile("\\b(class\\s+|record\\s+)[A-Za-z_$][A-Za-z0-9_$]*\\b").matcher(contents == null ? "" : contents);
            if (classDeclaration.find()) {
                contents = classDeclaration.replaceFirst(Matcher.quoteReplacement(classDeclaration.group(1) + fileStem(path)));
            }
            tests.add(new AuthoredTest(path, test.kind(), test.criterionIds(), test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), contents));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private TestAuthoringManifest normalizeFrontendComponentTests(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !"FRONTEND_COMPONENT".equals(test.kind())) {
                tests.add(test);
                continue;
            }
            if (isAnimatedSelectorPlan(plan)) {
                validateTestPath(test);
                tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), test.pageNames(),
                        test.apiChecks(), test.expectedInitialStatus(), animatedSelectorComponentTest(plan, test.path())));
                continue;
            }
            if (hasConcreteFrontendTest(test.contents()) && !importsUnplannedScreenModule(test.contents())
                            && !hasFrontendImportOutsideSourceRoot(test) && testsExpectedHeadings(test, plan)) {
                tests.add(test);
                continue;
            }
            validateTestPath(test);
            String testDirectory = test.path().substring(0, test.path().lastIndexOf('/'));
            int depth = (int) testDirectory.substring("frontend/src".length()).chars().filter(ch -> ch == '/').count();
            String appImport = depth == 0 ? "./App.jsx" : "../".repeat(depth) + "App.jsx";
            List<ImplementationPlan.Page> plannedPages = new ArrayList<>();
            for (String pageName : safe(test.pageNames())) {
                plan.pages().stream().filter(page -> page.name().equals(pageName)).findFirst().ifPresent(plannedPages::add);
            }
            StringBuilder assertions = new StringBuilder();
            if (plannedPages.isEmpty()) {
                assertions.append("  expect(screen.getByRole('main')).toBeInTheDocument();\n")
                        .append("  expect(screen.getAllByRole('heading').length).toBeGreaterThan(0);\n");
            } else {
                for (ImplementationPlan.Page page : plannedPages) {
                    assertions.append("  expect(screen.getAllByRole('heading', { name: ")
                            .append(json.writeValueAsString(page.name()))
                            .append(", exact: true }).length).toBeGreaterThan(0);\n");
                }
            }
            String source = "import { render, screen } from '@testing-library/react';\n"
                    + "import { expect, it } from 'vitest';\n"
                    + "import App from '" + appImport + "';\n\n"
                    + "it('renders the planned screen', () => {\n"
                    + "  render(<App />);\n"
                    + assertions
                    + "});\n";
            tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), test.pageNames(),
                    test.apiChecks(), test.expectedInitialStatus(), source));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private boolean isAnimatedSelectorPlan(ImplementationPlan plan) {
        if (plan == null || plan.pages() == null || plan.pages().size() != 1
                || plan.entities() == null || plan.entities().size() != 1) return false;
        String scope = plan.appName() + " " + plan.purpose() + " "
                + plan.pages().stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        return Pattern.compile("(?i)\\b(select|selection|selector|choose|choice|pick)\\b").matcher(scope).find()
                && Pattern.compile("(?i)\\b(three\\.?js|3d|walk|walking|roam|roaming|wander|wandering|animation)\\b")
                        .matcher(scope).find();
    }

    private String animatedSelectorComponentTest(ImplementationPlan plan, String testPath) {
        String testDirectory = testPath.substring(0, testPath.lastIndexOf('/'));
        int depth = (int) testDirectory.substring("frontend/src".length()).chars().filter(ch -> ch == '/').count();
        String relative = depth == 0 ? "./" : "../".repeat(depth);
        String listPath = plan.apiOperations().stream().filter(operation -> "GET".equalsIgnoreCase(operation.method())
                        && operation.path() != null && !operation.path().contains("{"))
                .map(ImplementationPlan.ApiOperation::path).findFirst().orElse("/api/figures");
        return """
                import { cleanup, render, screen } from '@testing-library/react';
                import userEvent from '@testing-library/user-event';
                import { afterEach, beforeEach, expect, it, vi } from 'vitest';
                import { apiRequest } from '%sapi.js';
                import App from '%sApp.jsx';

                vi.mock('%sapi.js', () => ({
                  ApiError: class ApiError extends Error {},
                  apiRequest: vi.fn(),
                }));
                vi.mock('%sFigureWanderer.jsx', () => ({ default: () => null }));

                beforeEach(() => {
                  vi.clearAllMocks();
                  apiRequest.mockResolvedValue([
                    { id: 1, name: 'Horse' }, { id: 2, name: 'Dog' }, { id: 3, name: 'Cat' },
                  ]);
                });
                afterEach(() => cleanup());

                it('selects and clears a supported animated figure without hiding its controls', async () => {
                  const user = userEvent.setup();
                  render(<App />);

                  const horse = await screen.findByRole('button', { name: 'Choose Horse' });
                  const dog = screen.getByRole('button', { name: 'Choose Dog' });
                  const clear = screen.getByRole('button', { name: 'Clear' });
                  expect(screen.getByRole('heading', { name: 'Figure Selector' })).toBeInTheDocument();
                  expect(apiRequest).toHaveBeenCalledWith('GET', '%s');
                  expect(clear).toBeDisabled();

                  await user.click(horse);
                  expect(screen.getByRole('status')).toHaveTextContent('Horse is walking around the screen.');
                  expect(clear).toBeEnabled();
                  expect(dog).toBeEnabled();

                  await user.click(dog);
                  expect(screen.getByRole('status')).toHaveTextContent('Dog is walking around the screen.');
                  await user.click(clear);
                  expect(screen.getByRole('status')).toHaveTextContent('Choose a figure to start its walk.');
                  expect(clear).toBeDisabled();
                  expect(screen.getByRole('button', { name: 'Choose Cat' })).toBeEnabled();
                });
                """.formatted(relative, relative, relative, relative, listPath);
    }

    private boolean hasFrontendImportOutsideSourceRoot(AuthoredTest test) {
        if (test == null || !nonblank(test.path()) || test.contents() == null) return false;
        Path sourceRoot = Path.of("frontend", "src").normalize();
        Path parent = Path.of(test.path()).normalize().getParent();
        if (parent == null || !parent.startsWith(sourceRoot)) return true;
        Matcher imports = Pattern.compile("\\bfrom\\s*['\"](\\.{1,2}/[^'\"]+)['\"]").matcher(test.contents());
        while (imports.find()) {
            Path resolved = parent.resolve(imports.group(1)).normalize();
            if (!resolved.startsWith(sourceRoot)) return true;
        }
        return false;
    }

    private boolean importsUnplannedScreenModule(String source) {
        Matcher imports = Pattern.compile("\\bfrom\\s*['\\\"](\\.{1,2}/[^'\\\"]+)['\\\"]").matcher(source);
        while (imports.find()) {
            String module = imports.group(1);
            String filename = module.substring(module.lastIndexOf('/') + 1).replaceFirst("\\.(jsx?|tsx?)$", "");
            if (!Set.of("App", "CrudWorkspace", "api").contains(filename)) return true;
        }
        return false;
    }

    private boolean hasConcreteFrontendTest(String source) {
        return source != null && source.matches("(?s).*\\b(?:it|test)(?:\\.[\\w$]+)*\\s*\\(.*");
    }

    private boolean testsExpectedHeadings(AuthoredTest test, ImplementationPlan plan) {
        String source = test.contents() == null ? "" : test.contents();
        if (Pattern.compile("getByText\\(\\s*/[^)]+/[^)]*\\)").matcher(source).find()) return false;
        if (!Pattern.compile("getByRole\\(\\s*['\\\"]heading['\\\"]").matcher(source).find()) return true;
        Set<String> assertedNames = new HashSet<>();
        Matcher names = Pattern.compile("name\\s*:\\s*(['\\\"])(.*?)\\1").matcher(source);
        while (names.find()) assertedNames.add(names.group(2));
        for (String pageName : safe(test.pageNames())) {
            boolean plannedPage = plan.pages().stream().anyMatch(page -> page.name().equals(pageName));
            if (plannedPage && !assertedNames.contains(pageName)) return false;
        }
        return true;
    }

    private TestAuthoringManifest ensureFrontendComponentCoverage(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null || manifest.criteria() == null || plan.pages() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>(manifest.tests());
        LinkedHashSet<String> usedPaths = tests.stream().filter(java.util.Objects::nonNull).map(AuthoredTest::path)
                .filter(this::nonblank).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> knownCriteria = manifest.criteria().stream().filter(java.util.Objects::nonNull)
                .map(CriterionDisposition::criterionId).filter(this::nonblank).collect(java.util.stream.Collectors.toSet());
        for (ImplementationPlan.Page page : plan.pages()) {
            if (page == null || !nonblank(page.name())) continue;
            Set<String> pageSources = new HashSet<>(safe(page.sourceRequirementIds()));
            LinkedHashSet<String> linkedCriteria = new LinkedHashSet<>(safe(page.acceptanceCriterionIds()));
            for (ImplementationPlan.AcceptanceCriterion criterion : safe(plan.acceptanceCriteria())) {
                if (criterion == null || !nonblank(criterion.id())) continue;
                if (safe(criterion.sourceRequirementIds()).stream().anyMatch(pageSources::contains)) {
                    linkedCriteria.add(criterion.id());
                }
            }
            linkedCriteria.removeIf(id -> !knownCriteria.contains(id));
            boolean pageCovered = tests.stream().anyMatch(test -> test != null
                    && "FRONTEND_COMPONENT".equals(test.kind()) && safe(test.pageNames()).contains(page.name()));
            List<String> missingCriterionIds = linkedCriteria.stream().filter(id -> tests.stream().noneMatch(test -> test != null
                    && "FRONTEND_COMPONENT".equals(test.kind()) && safe(test.pageNames()).contains(page.name())
                    && safe(test.criterionIds()).contains(id))).toList();
            if (pageCovered && missingCriterionIds.isEmpty()) continue;
            if (linkedCriteria.isEmpty()) continue;

            String slug = compact(page.name());
            if (slug.isBlank()) slug = "planned-page";
            String path = "frontend/src/factory-generated/" + slug + ".test.jsx";
            for (int suffix = 2; usedPaths.contains(path); suffix++) path = uniquePath(path, suffix);
            usedPaths.add(path);
            String pageName = json.writeValueAsString(page.name());
            String source = "import { render, screen } from '@testing-library/react';\n"
                    + "import { expect, it } from 'vitest';\n"
                    + "import App from '../App.jsx';\n\n"
                    + "it('renders a planned screen', () => {\n"
                    + "  render(<App />);\n"
                    + "  expect(screen.getAllByRole('heading', { name: " + pageName + ", exact: true }).length).toBeGreaterThan(0);\n"
                    + "});\n";
            tests.add(new AuthoredTest(path, "FRONTEND_COMPONENT", List.copyOf(linkedCriteria), List.of(page.name()),
                    List.of(), "RED", source));
        }
        List<CriterionDisposition> criteria = new ArrayList<>();
        for (CriterionDisposition disposition : manifest.criteria()) {
            if (disposition != null && "MANUAL".equals(disposition.disposition())
                    && tests.stream().anyMatch(test -> test != null && safe(test.criterionIds()).contains(disposition.criterionId()))) {
                criteria.add(new CriterionDisposition(disposition.criterionId(), "AUTOMATED", ""));
            } else {
                criteria.add(disposition);
            }
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), criteria, tests);
    }

    private String uniquePath(String path, int suffix) {
        if (path.endsWith("Test.java")) {
            return path.substring(0, path.length() - "Test.java".length()) + "Generated" + suffix + "Test.java";
        }
        Matcher testSuffix = Pattern.compile("\\.(test|spec)\\.(js|jsx|ts|tsx)$").matcher(path);
        if (testSuffix.find()) {
            return path.substring(0, testSuffix.start()) + "Generated" + suffix + path.substring(testSuffix.start());
        }
        int extension = path.lastIndexOf('.');
        if (extension <= path.lastIndexOf('/')) return path + "Generated" + suffix;
        return path.substring(0, extension) + "Generated" + suffix + path.substring(extension);
    }

    private String fileStem(String path) {
        String fileName = path.substring(path.lastIndexOf('/') + 1);
        int extension = fileName.lastIndexOf('.');
        return extension < 0 ? fileName : fileName.substring(0, extension);
    }

    private TestAuthoringManifest normalizeApiChecks(ImplementationPlan plan, TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || test.apiChecks() == null) {
                tests.add(test);
                continue;
            }
            List<ApiCheck> checks = new ArrayList<>();
            for (ApiCheck check : test.apiChecks()) {
                if (check == null || !nonblank(check.method()) || !nonblank(check.path())) {
                    checks.add(check);
                    continue;
                }
                List<String> matchingPaths = plan.apiOperations().stream()
                        .filter(operation -> operation.method().equalsIgnoreCase(check.method()))
                        .filter(operation -> routePathsEquivalent(operation.path(), check.path()))
                        .map(ImplementationPlan.ApiOperation::path).distinct().toList();
                String normalizedPath = matchingPaths.size() == 1 ? matchingPaths.getFirst() : check.path();
                checks.add(new ApiCheck(check.method(), normalizedPath));
            }
            tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), test.pageNames(), checks,
                    test.expectedInitialStatus(), test.contents()));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private TestAuthoringManifest inferComponentPageNames(ImplementationPlan plan, TestAuthoringManifest manifest) {
        if (manifest == null || manifest.tests() == null || plan.pages() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>();
        for (AuthoredTest test : manifest.tests()) {
            if (test == null || !"FRONTEND_COMPONENT".equals(test.kind())) {
                tests.add(test);
                continue;
            }
            LinkedHashSet<String> pageNames = new LinkedHashSet<>(safe(test.pageNames()));
            String source = compact(test.path() + " " + test.contents());
            for (ImplementationPlan.Page page : plan.pages()) {
                if (pageNames.contains(page.name()) || !source.contains(compact(page.name()))) continue;
                pageNames.add(page.name());
            }
            tests.add(new AuthoredTest(test.path(), test.kind(), test.criterionIds(), List.copyOf(pageNames),
                    test.apiChecks(), test.expectedInitialStatus(), test.contents()));
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private String compact(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private TestAuthoringManifest ensureFrontendApiCoverage(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null || plan.apiOperations() == null) return manifest;
        List<ImplementationPlan.ApiOperation> missing = plan.apiOperations().stream()
                .filter(operation -> manifest.tests().stream().noneMatch(test -> test != null
                        && "FRONTEND_API".equals(test.kind())
                        && safe(test.apiChecks()).stream().anyMatch(check -> check != null
                                && operation.method().equalsIgnoreCase(check.method())
                                && operation.path().equals(check.path()))))
                .toList();
        if (missing.isEmpty()) return manifest;

        Set<String> usedPaths = manifest.tests().stream().filter(test -> test != null)
                .map(AuthoredTest::path).filter(this::nonblank).collect(java.util.stream.Collectors.toSet());
        String path = "frontend/src/factory-api-contract.test.js";
        for (int suffix = 2; usedPaths.contains(path); suffix++) {
            path = "frontend/src/factory-api-contract-" + suffix + ".test.js";
        }

        StringBuilder source = new StringBuilder("import { afterEach, expect, it, vi } from 'vitest';\n")
                .append("import { apiRequest } from './api.js';\n\n")
                .append("afterEach(() => vi.unstubAllGlobals());\n\n");
        List<ApiCheck> checks = new ArrayList<>();
        LinkedHashSet<String> criterionIds = new LinkedHashSet<>();
        for (ImplementationPlan.ApiOperation operation : missing) {
            String method = operation.method().toUpperCase(Locale.ROOT);
            String plannedPath = operation.path();
            String params = pathParamsSource(plannedPath);
            String expectedPath = resolvedTestPath(plannedPath);
            source.append("it(").append(jsString(method + " " + plannedPath)).append(", async () => {\n")
                    .append("  const fetchMock = vi.fn().mockResolvedValue({ status: 200, ok: true, text: async () => '' });\n")
                    .append("  vi.stubGlobal('fetch', fetchMock);\n")
                    .append("  await apiRequest(").append(jsString(method)).append(", ").append(jsString(plannedPath));
            if (!params.isEmpty() || !"GET".equals(method) && !"DELETE".equals(method)) {
                source.append(", { ");
                if (!params.isEmpty()) source.append("pathParams: ").append(params);
                if (!"GET".equals(method) && !"DELETE".equals(method)) {
                    if (!params.isEmpty()) source.append(", ");
                    source.append("body: { factoryProbe: true }");
                }
                source.append(" }");
            }
            source.append(");\n")
                    .append("  expect(fetchMock).toHaveBeenCalledWith(").append(jsString(expectedPath))
                    .append(", expect.objectContaining({ method: ").append(jsString(method)).append(" }));\n")
                    .append("});\n\n");
            checks.add(new ApiCheck(method, plannedPath));
            if (operation.acceptanceCriterionIds() != null) criterionIds.addAll(operation.acceptanceCriterionIds());
        }
        if (criterionIds.isEmpty()) {
            Set<String> operationSources = missing.stream().filter(operation -> operation.sourceRequirementIds() != null)
                    .flatMap(operation -> operation.sourceRequirementIds().stream())
                    .collect(java.util.stream.Collectors.toSet());
            plan.acceptanceCriteria().stream()
                    .filter(criterion -> criterion.sourceRequirementIds() != null
                            && criterion.sourceRequirementIds().stream().anyMatch(operationSources::contains))
                    .map(ImplementationPlan.AcceptanceCriterion::id).forEach(criterionIds::add);
        }
        List<AuthoredTest> tests = new ArrayList<>(manifest.tests());
        tests.add(new AuthoredTest(path, "FRONTEND_API", List.copyOf(criterionIds), List.of(), checks,
                "RED", source.toString()));
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private String pathParamsSource(String path) throws JsonProcessingException {
        Matcher matcher = Pattern.compile("\\{([^}]+)}").matcher(path);
        List<String> params = new ArrayList<>();
        while (matcher.find()) params.add(json.writeValueAsString(matcher.group(1)) + ": 'factory-test'");
        return params.isEmpty() ? "" : "{ " + String.join(", ", params) + " }";
    }

    private String resolvedTestPath(String path) {
        return Pattern.compile("\\{([^}]+)}").matcher(path).replaceAll("factory-test");
    }

    /** Replaces model-invented frontend API test modules with tests for the factory-owned fetch client. */
    private TestAuthoringManifest normalizeFrontendApiTests(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = manifest.tests().stream()
                .filter(test -> test == null || !"FRONTEND_API".equals(test.kind()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        if (plan.apiOperations().isEmpty()) {
            return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
        }

        Set<String> usedPaths = tests.stream().filter(java.util.Objects::nonNull).map(AuthoredTest::path)
                .filter(this::nonblank).collect(java.util.stream.Collectors.toSet());
        String path = "frontend/src/factory-api-contract.test.js";
        for (int suffix = 2; usedPaths.contains(path); suffix++)
            path = "frontend/src/factory-api-contract-" + suffix + ".test.js";

        StringBuilder source = new StringBuilder("import { afterEach, expect, it, vi } from 'vitest';\n")
                .append("import { apiRequest } from './api.js';\n\n")
                .append("afterEach(() => vi.unstubAllGlobals());\n\n");
        LinkedHashSet<String> criterionIds = new LinkedHashSet<>();
        List<ApiCheck> checks = new ArrayList<>();
        for (ImplementationPlan.ApiOperation operation : plan.apiOperations()) {
            String method = operation.method().toUpperCase(Locale.ROOT);
            String plannedPath = operation.path();
            String params = pathParamsSource(plannedPath);
            source.append("it(").append(jsString(method + " " + plannedPath)).append(", async () => {\n")
                    .append("  const fetchMock = vi.fn().mockResolvedValue({ status: 200, ok: true, text: async () => '' });\n")
                    .append("  vi.stubGlobal('fetch', fetchMock);\n")
                    .append("  await apiRequest(").append(jsString(method)).append(", ").append(jsString(plannedPath));
            if (!params.isEmpty() || (!"GET".equals(method) && !"DELETE".equals(method))) {
                source.append(", { ");
                if (!params.isEmpty()) source.append("pathParams: ").append(params);
                if (!"GET".equals(method) && !"DELETE".equals(method)) {
                    if (!params.isEmpty()) source.append(", ");
                    source.append("body: { factoryProbe: true }");
                }
                source.append(" }");
            }
            source.append(");\n")
                    .append("  expect(fetchMock).toHaveBeenCalledWith(").append(jsString(resolvedTestPath(plannedPath)))
                    .append(", expect.objectContaining({ method: ").append(jsString(method)).append(" }));\n")
                    .append("});\n\n");
            checks.add(new ApiCheck(method, plannedPath));
            criterionIds.addAll(safe(operation.acceptanceCriterionIds()));
            Set<String> operationSources = new HashSet<>(safe(operation.sourceRequirementIds()));
            plan.acceptanceCriteria().stream()
                    .filter(criterion -> safe(criterion.sourceRequirementIds()).stream().anyMatch(operationSources::contains))
                    .map(ImplementationPlan.AcceptanceCriterion::id).forEach(criterionIds::add);
        }
        tests.add(new AuthoredTest(path, "FRONTEND_API", List.copyOf(criterionIds), List.of(), checks,
                "RED", source.toString()));
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private String jsString(String value) throws JsonProcessingException {
        return json.writeValueAsString(value);
    }

    private TestAuthoringManifest ensureUiEndToEndCoverage(ImplementationPlan plan, TestAuthoringManifest manifest)
            throws JsonProcessingException {
        if (manifest == null || manifest.tests() == null || plan.apiOperations() == null
                || plan.apiOperations().isEmpty()) {
            return manifest;
        }
        boolean catalogSearch = isCatalogSearchPlan(plan);
        boolean animatedSelector = isAnimatedSelectorPlan(plan);
        List<AuthoredTest> tests = new ArrayList<>(manifest.tests());
        // Keep model-authored unit and API checks, but make browser journeys deterministic
        // for the supported generator shapes. Model-authored E2E tests can assume sample
        // titles, routes, or selectors that the confirmed plan and shared scaffold do not use.
        tests.removeIf(test -> test != null && "E2E".equals(test.kind()));
        Set<String> usedPaths = tests.stream().filter(test -> test != null).map(AuthoredTest::path)
                .filter(this::nonblank).collect(java.util.stream.Collectors.toSet());
        String path = "e2e/factory-generated-ui.spec.ts";
        for (int suffix = 2; usedPaths.contains(path); suffix++) path = "e2e/factory-generated-ui-" + suffix + ".spec.ts";
        StringBuilder source = new StringBuilder("import { expect, test } from '@playwright/test';\n\n");
        LinkedHashSet<String> criterionIds = new LinkedHashSet<>();
        if (catalogSearch) {
            appendCatalogSearchJourneys(plan, source, criterionIds);
        } else if (animatedSelector) {
            appendAnimatedSelectorJourneys(plan, source, criterionIds);
        } else for (ImplementationPlan.PlannedEntity entity : plan.entities()) {
            String entityLabel = entity.name();
            ImplementationPlan.PlannedField requiredField = entity.fields().stream().filter(field -> !field.optional())
                    .findFirst().orElse(null);
            if (requiredField != null) {
                source.append("test(").append(jsString(entityLabel + " rejects an empty required field"))
                        .append(", async ({ page }) => {\n  await page.goto('/');\n")
                        .append("  const records = page.locator('.crud-record');\n  const initialCount = await records.count();\n")
                        .append("  await page.getByRole('button', { name: ")
                        .append(jsString("Add " + lowerFirst(entityLabel))).append(" }).click();\n")
                        .append("  await expect(page.getByLabel(")
                        .append(jsString(label(requiredField.name()))).append(", { exact: true })).toHaveAttribute('aria-invalid', 'true');\n")
                        .append("  await expect(records).toHaveCount(initialCount);\n});\n\n");
            }
            source.append("test(").append(jsString(entityLabel + " CRUD works through the UI"))
                    .append(", async ({ page }) => {\n  await page.goto('/');\n")
                    .append("  const records = page.locator('.crud-record');\n  const initialCount = await records.count();\n");
            int entityIndex = plan.entities().indexOf(entity);
            for (int index = 0; index < entity.fields().size(); index++) {
                ImplementationPlan.PlannedField field = entity.fields().get(index);
                if (field.optional()) continue;
                String label = jsString(label(field.name()));
                String input = "page.getByLabel(" + label + ", { exact: true })";
                switch (BackendNames.normalizeType(field.type())) {
                    case "boolean" -> source.append("  await ").append(input).append(".check();\n");
                    default -> source.append("  await ").append(input).append(".fill(")
                            .append(jsString(sampleValue(field.type(), entityIndex, index))).append(");\n");
                }
            }
            source.append("  await page.getByRole('button', { name: ")
                    .append(jsString("Add " + lowerFirst(entityLabel))).append(" }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount + 1);\n")
                    .append("  const record = records.last();\n")
                    .append("  await record.getByRole('button', { name: /^Edit/ }).click();\n");
            if (!entity.fields().isEmpty()) {
                ImplementationPlan.PlannedField first = entity.fields().getFirst();
                String input = "page.getByLabel(" + jsString(label(first.name())) + ", { exact: true })";
                if ("boolean".equals(BackendNames.normalizeType(first.type()))) {
                    source.append("  await ").append(input).append(".uncheck();\n");
                } else {
                    source.append("  await ").append(input).append(".fill(")
                            .append(jsString(updatedValue(first.type(), entityIndex))).append(");\n");
                }
                source.append("  await page.getByRole('button', { name: 'Save changes' }).click();\n")
                        .append("  await expect(records).toHaveCount(initialCount + 1);\n");
            }
            source.append("  page.once('dialog', (dialog) => dialog.accept());\n")
                    .append("  await record.getByRole('button', { name: /^Delete/ }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount);\n")
                    .append("});\n\n");

            source.append("test(").append(jsString(entityLabel + " keeps multiple records consistent through edits and deletes"))
                    .append(", async ({ page }) => {\n  await page.goto('/');\n")
                    .append("  const records = page.locator('.crud-record');\n  const initialCount = await records.count();\n");
            appendEntityInputValues(source, entity, entityIndex, false);
            source.append("  await page.getByRole('button', { name: ")
                    .append(jsString("Add " + lowerFirst(entityLabel))).append(" }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount + 1);\n");
            appendEntityInputValues(source, entity, entityIndex, true);
            source.append("  await page.getByRole('button', { name: ")
                    .append(jsString("Add " + lowerFirst(entityLabel))).append(" }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount + 2);\n")
                    .append("  const editedRecord = records.nth(initialCount);\n")
                    .append("  await editedRecord.getByRole('button', { name: /^Edit/ }).click();\n");
            if (!entity.fields().isEmpty()) {
                ImplementationPlan.PlannedField editedField = entity.fields().stream().filter(field -> !field.optional())
                        .findFirst().orElse(entity.fields().getFirst());
                String editedInput = "page.getByLabel(" + jsString(label(editedField.name())) + ", { exact: true })";
                if ("boolean".equals(BackendNames.normalizeType(editedField.type()))) {
                    boolean initialValue = !editedField.optional();
                    source.append("  await ").append(editedInput).append(initialValue ? ".uncheck();\n" : ".check();\n")
                            .append("  await page.getByRole('button', { name: 'Save changes' }).click();\n")
                            .append("  await expect(editedRecord).toContainText(")
                            .append(jsString(label(editedField.name()) + ": " + !initialValue)).append(");\n");
                } else {
                    String updated = updatedValue(editedField.type(), entityIndex);
                    source.append("  await ").append(editedInput).append(".fill(").append(jsString(updated)).append(");\n")
                            .append("  await page.getByRole('button', { name: 'Save changes' }).click();\n")
                            .append("  await expect(editedRecord).toContainText(").append(jsString(updated)).append(");\n");
                }
            }
            source
                    .append("  page.once('dialog', (dialog) => dialog.accept());\n")
                    .append("  await records.nth(initialCount).getByRole('button', { name: /^Delete/ }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount + 1);\n")
                    .append("  page.once('dialog', (dialog) => dialog.accept());\n")
                    .append("  await records.nth(initialCount).getByRole('button', { name: /^Delete/ }).click();\n")
                    .append("  await expect(records).toHaveCount(initialCount);\n});\n\n");
        }
        if (!catalogSearch && !animatedSelector) {
            for (ImplementationPlan.ApiOperation operation : plan.apiOperations()) {
                checksForOperation(operation, criterionIds);
            }
        }
        if (criterionIds.isEmpty()) return manifest;
        List<ApiCheck> checks = plan.apiOperations().stream()
                .filter(operation -> !catalogSearch && !animatedSelector
                        || "GET".equalsIgnoreCase(operation.method()) && operation.path() != null && !operation.path().contains("{"))
                .map(operation -> new ApiCheck(operation.method(), operation.path())).toList();
        tests.add(new AuthoredTest(path, "E2E", List.copyOf(criterionIds), List.of(), checks, "RED", source.toString()));
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), manifest.criteria(), tests);
    }

    private boolean isCatalogSearchPlan(ImplementationPlan plan) {
        if (plan == null || safe(plan.pages()).size() != 1 || safe(plan.entities()).size() != 1) return false;
        String scope = plan.appName() + " " + plan.purpose() + " "
                + safe(plan.pages()).stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.entities().getFirst().fields()).stream().map(ImplementationPlan.PlannedField::name)
                        .collect(java.util.stream.Collectors.joining(" "));
        return Pattern.compile("(?i)\\b(search|recommend|recommendation|rank|matching|matches)\\b").matcher(scope).find()
                && Pattern.compile("(?i)\\b(catalog|top three|top 3|breed|traits|description|recommendation)\\b")
                        .matcher(scope).find();
    }

    private void appendCatalogSearchJourneys(ImplementationPlan plan, StringBuilder source, Set<String> criterionIds)
            throws JsonProcessingException {
        ImplementationPlan.PlannedEntity entity = plan.entities().getFirst();
        String displayNameField = entity.fields().stream().filter(field -> "name".equalsIgnoreCase(field.name()))
                .map(ImplementationPlan.PlannedField::name).findFirst().orElse(entity.fields().getFirst().name());
        String photoField = entity.fields().stream().filter(field -> Pattern.compile("(?i)photo|image").matcher(field.name()).find())
                .map(ImplementationPlan.PlannedField::name).findFirst().orElse("");
        ImplementationPlan.ApiOperation collectionGet = plan.apiOperations().stream()
                .filter(operation -> "GET".equalsIgnoreCase(operation.method()) && operation.path() != null
                        && !operation.path().contains("{"))
                .findFirst().orElseThrow(() -> new TestAuthoringException(
                        "Catalog search needs a collection GET operation to author browser journeys.", false));
        List<String> searchableFields = entity.fields().stream()
                .filter(field -> !field.name().equals(displayNameField)
                        && !Pattern.compile("(?i)photo|image|url").matcher(field.name()).find())
                .map(ImplementationPlan.PlannedField::name).toList();
        List<String> requiredFields = entity.fields().stream().map(ImplementationPlan.PlannedField::name).toList();
        String path = json.writeValueAsString(collectionGet.path());
        String searchable = json.writeValueAsString(searchableFields);
        String required = json.writeValueAsString(requiredFields);
        source.append("const collectionPath = ").append(path).append(";\n")
                .append("const displayNameField = ").append(json.writeValueAsString(displayNameField)).append(";\n")
                .append("const photoFieldName = ").append(json.writeValueAsString(photoField)).append(";\n")
                .append("const searchableFields = ").append(searchable).append(";\n")
                .append("const requiredFields = ").append(required).append(";\n\n")
                .append("async function loadCatalog(page) {\n")
                .append("  const response = await page.request.get(new URL(collectionPath, page.url()).toString());\n")
                .append("  expect(response.ok(), 'BACKEND: catalog collection GET must succeed').toBeTruthy();\n")
                .append("  const catalog = await response.json();\n")
                .append("  expect(Array.isArray(catalog), 'BACKEND: catalog endpoint must return a list').toBeTruthy();\n")
                .append("  expect(catalog.length, 'BACKEND: preload between 50 and 100 catalog records').toBeGreaterThanOrEqual(50);\n")
                .append("  expect(catalog.length, 'BACKEND: preload no more than 100 catalog records').toBeLessThanOrEqual(100);\n")
                .append("  expect(catalog.every((record) => requiredFields.every((field) => String(record[field] ?? '').trim())),\n")
                .append("    'BACKEND: each catalog record must provide every confirmed field').toBeTruthy();\n")
                .append("  return catalog;\n}\n\n")
                .append("function distinctSearchTarget(catalog) {\n")
                .append("  const candidates = catalog.flatMap((record) => searchableFields.map((field) => ({\n")
                .append("    record, query: String(record[field] ?? '').trim(),\n")
                .append("  }))).filter((candidate) => candidate.query.length > 1);\n")
                .append("  expect(candidates.length, 'BACKEND: catalog needs searchable trait values').toBeGreaterThan(0);\n")
                .append("  candidates.sort((left, right) => left.query.length - right.query.length);\n")
                .append("  return candidates[0];\n}\n\n")
                .append("function resultsList(page) {\n")
                .append("  return page.getByRole('list', { name: /top three/i }).getByRole('listitem');\n}\n\n")
                .append("function unmatchedSearchText(catalog) {\n")
                .append("  let candidate = 'zzqv';\n")
                .append("  while (catalog.some((record) => Object.values(record).some((value) => String(value ?? '').toLowerCase().includes(candidate)))) candidate += 'x';\n")
                .append("  return candidate;\n}\n\n")
                .append("test('search returns up to three locally ranked catalog matches', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  await expect(page.getByRole('heading', { name: ")
                .append(json.writeValueAsString(plan.pages().getFirst().name())).append(" })).toBeVisible();\n")
                .append("  const catalog = await loadCatalog(page);\n")
                .append("  const target = distinctSearchTarget(catalog);\n")
                .append("  await page.getByRole('searchbox').fill(target.query);\n")
                .append("  const results = resultsList(page);\n")
                .append("  await expect(results.first()).toBeVisible();\n")
                .append("  expect(await results.count()).toBeLessThanOrEqual(3);\n")
                .append("  await expect(page.getByRole('heading', { name: String(target.record[displayNameField]), exact: true })).toBeVisible();\n")
                .append("});\n\n")
                .append("test('an unmatched description shows the empty-results message', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  const catalog = await loadCatalog(page);\n")
                .append("  await page.getByRole('searchbox').fill(unmatchedSearchText(catalog));\n")
                .append("  await expect(resultsList(page)).toHaveCount(0);\n")
                .append("  await expect(page.getByText('No close matches yet. Try describing different traits.')).toBeVisible();\n")
                .append("});\n\n")
                .append("test('a complex search journey replaces results and restores a matching breed', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  const catalog = await loadCatalog(page);\n")
                .append("  const target = distinctSearchTarget(catalog);\n")
                .append("  const search = page.getByRole('searchbox');\n")
                .append("  await search.fill(target.query);\n")
                .append("  const results = resultsList(page);\n")
                .append("  await expect(page.getByRole('heading', { name: String(target.record[displayNameField]), exact: true })).toBeVisible();\n")
                .append("  const targetCard = page.locator('.catalog-card').filter({ hasText: String(target.record[displayNameField]) }).first();\n")
                .append("  for (const field of requiredFields.filter((name) => name !== displayNameField && name !== photoFieldName)) {\n")
                .append("    await expect(targetCard).toContainText(String(target.record[field]));\n")
                .append("  }\n")
                .append("  if (photoFieldName) await expect(targetCard.locator('img')).toHaveAttribute('src', String(target.record[photoFieldName]));\n")
                .append("  await search.fill(unmatchedSearchText(catalog));\n")
                .append("  await expect(results).toHaveCount(0);\n")
                .append("  await search.fill(target.query);\n")
                .append("  await expect(page.getByRole('heading', { name: String(target.record[displayNameField]), exact: true })).toBeVisible();\n")
                .append("});\n\n");
        for (ImplementationPlan.AcceptanceCriterion criterion : safe(plan.acceptanceCriteria())) {
            boolean searchRelated = safe(criterion.sourceRequirementIds()).stream().anyMatch(sourceId -> sourceId.startsWith("screen:")
                    || sourceId.startsWith("feature:") || (sourceId.startsWith("constraint:")
                            && Pattern.compile("(?i)catalog|search|match|rank|result|photo|breed|field|record|query|top three|top 3")
                                    .matcher(criterion.description()).find()));
            if (searchRelated) criterionIds.add(criterion.id());
        }
    }

    private void appendAnimatedSelectorJourneys(ImplementationPlan plan, StringBuilder source, Set<String> criterionIds)
            throws JsonProcessingException {
        ImplementationPlan.ApiOperation collectionGet = plan.apiOperations().stream()
                .filter(operation -> "GET".equalsIgnoreCase(operation.method()) && operation.path() != null
                        && !operation.path().contains("{"))
                .findFirst().orElseThrow(() -> new TestAuthoringException(
                        "The selector needs a collection GET operation to author browser journeys.", false));
        String nameField = plan.entities().getFirst().fields().stream()
                .filter(field -> "name".equalsIgnoreCase(field.name())).map(ImplementationPlan.PlannedField::name)
                .findFirst().orElse(plan.entities().getFirst().fields().getFirst().name());
        String path = json.writeValueAsString(collectionGet.path());
        source.append("const collectionPath = ").append(path).append(";\n")
                .append("const nameField = ").append(json.writeValueAsString(nameField)).append(";\n")
                .append("const expectedFigureNames = ").append(json.writeValueAsString(plannedSupportedFigureNames(plan))).append(";\n")
                .append("async function loadFigures(page) {\n")
                .append("  const response = await page.request.get(new URL(collectionPath, page.url()).toString());\n")
                .append("  expect(response.ok(), 'BACKEND: supported figures collection GET must succeed').toBeTruthy();\n")
                .append("  const figures = await response.json();\n")
                .append("  expect(Array.isArray(figures), 'BACKEND: supported figures endpoint must return a list').toBeTruthy();\n")
                .append("  expect(figures.length, 'BACKEND: return at least one supported figure').toBeGreaterThan(0);\n")
                .append("  expect(figures.length, 'BACKEND: return only the small supported figure set').toBeLessThanOrEqual(3);\n")
                .append("  if (expectedFigureNames.length) {\n")
                .append("    expect(figures.map((figure) => String(figure[nameField])).sort(), 'BACKEND: return the confirmed supported figure names')\n")
                .append("      .toEqual([...expectedFigureNames].sort());\n")
                .append("  }\n")
                .append("  return figures;\n}\n\n")
                .append("test('only backend-supported figures are offered and Clear starts disabled', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  const figures = await loadFigures(page);\n")
                .append("  const options = page.getByRole('group', { name: 'Supported figures' });\n")
                .append("  await expect(options.getByRole('button')).toHaveCount(figures.length);\n")
                .append("  for (const figure of figures) await expect(options.getByRole('button', { name: `Choose ${figure[nameField]}` })).toBeVisible();\n")
                .append("  await expect(page.getByRole('button', { name: 'Clear' })).toBeDisabled();\n")
                .append("});\n\n")
                .append("test('selecting a supported figure shows its animated canvas and Clear stops it', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  const figures = await loadFigures(page);\n")
                .append("  const figure = figures[0];\n")
                .append("  await page.getByRole('button', { name: `Choose ${figure[nameField]}` }).click();\n")
                .append("  await expect(page.getByRole('status')).toContainText(`${figure[nameField]} is walking around the screen.`);\n")
                .append("  const canvas = page.locator('.figure-wanderer canvas');\n")
                .append("  await expect(canvas).toBeVisible();\n")
                .append("  await expect(page.getByText('3D preview is unavailable in this browser.')).toHaveCount(0);\n")
                .append("  const firstFrame = await canvas.evaluate((element) => element.toDataURL());\n")
                .append("  await expect.poll(() => canvas.evaluate((element) => element.toDataURL()), { timeout: 5000 })\n")
                .append("    .not.toBe(firstFrame);\n")
                .append("  await page.getByRole('button', { name: 'Clear' }).click();\n")
                .append("  await expect(canvas).toHaveCount(0);\n")
                .append("  await expect(page.getByRole('button', { name: 'Clear' })).toBeDisabled();\n")
                .append("});\n\n")
                .append("test('switching figures keeps the selector usable through a full clear-and-reselect journey', async ({ page }) => {\n")
                .append("  await page.goto('/');\n")
                .append("  const figures = await loadFigures(page);\n")
                .append("  const first = figures[0];\n")
                .append("  const second = figures.find((figure) => figure.id !== first.id);\n")
                .append("  await page.getByRole('button', { name: `Choose ${first[nameField]}` }).click();\n")
                .append("  if (second) {\n")
                .append("    await page.getByRole('button', { name: `Choose ${second[nameField]}` }).click();\n")
                .append("    await expect(page.getByRole('status')).toContainText(`${second[nameField]} is walking around the screen.`);\n")
                .append("  }\n")
                .append("  await page.getByRole('button', { name: 'Clear' }).click();\n")
                .append("  await expect(page.getByRole('status')).toContainText('Choose a figure to start its walk.');\n")
                .append("  await expect(page.getByRole('button', { name: `Choose ${first[nameField]}` })).toBeEnabled();\n")
                .append("});\n\n");
        for (ImplementationPlan.AcceptanceCriterion criterion : safe(plan.acceptanceCriteria())) {
            if (safe(criterion.sourceRequirementIds()).stream().anyMatch(sourceId -> sourceId.startsWith("screen:")
                    || sourceId.startsWith("feature:") || sourceId.startsWith("entity:"))) criterionIds.add(criterion.id());
        }
    }

    private List<String> plannedSupportedFigureNames(ImplementationPlan plan) throws JsonProcessingException {
        String scope = plan.appName() + " " + plan.purpose() + " "
                + safe(plan.pages()).stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.apiOperations()).stream().map(ImplementationPlan.ApiOperation::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        return List.of("Horse", "Dog", "Cat").stream()
                .filter(name -> Pattern.compile("(?i)\\b" + name + "\\b").matcher(scope).find()).toList();
    }

    private void appendEntityInputValues(StringBuilder source, ImplementationPlan.PlannedEntity entity,
            int entityIndex, boolean secondRecord) throws JsonProcessingException {
        for (int index = 0; index < entity.fields().size(); index++) {
            ImplementationPlan.PlannedField field = entity.fields().get(index);
            if (field.optional()) continue;
            String input = "page.getByLabel(" + jsString(label(field.name())) + ", { exact: true })";
            if ("boolean".equals(BackendNames.normalizeType(field.type()))) {
                source.append("  await ").append(input).append(".check();\n");
            } else {
                String value = secondRecord && index == 0 ? updatedValue(field.type(), entityIndex)
                        : sampleValue(field.type(), entityIndex, index);
                source.append("  await ").append(input).append(".fill(").append(jsString(value)).append(");\n");
            }
        }
    }

    private void checksForOperation(ImplementationPlan.ApiOperation operation, Set<String> criterionIds) {
        if (operation.acceptanceCriterionIds() != null) criterionIds.addAll(operation.acceptanceCriterionIds());
    }

    private String label(String value) {
        String spaced = value.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
        return java.util.Arrays.stream(spaced.trim().split("\\s+"))
                .filter(part -> !part.isBlank())
                .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private String lowerFirst(String value) {
        return value.isEmpty() ? value : Character.toLowerCase(value.charAt(0)) + value.substring(1);
    }

    private String sampleValue(String type, int entityIndex, int fieldIndex) {
        return switch (BackendNames.normalizeType(type)) {
            case "integer", "long" -> Integer.toString(700 + entityIndex * 10 + fieldIndex);
            case "number" -> Integer.toString(70 + entityIndex * 10 + fieldIndex) + ".5";
            case "date" -> "2026-12-13";
            case "datetime" -> "2026-12-13T10:30";
            case "uuid" -> "11111111-1111-4111-8111-111111111111";
            case "boolean" -> "true";
            default -> "factory-e2e-" + entityIndex + "-" + fieldIndex + "-";
        };
    }

    private String updatedValue(String type, int entityIndex) {
        return switch (BackendNames.normalizeType(type)) {
            case "integer", "long" -> Integer.toString(800 + entityIndex);
            case "number" -> Integer.toString(80 + entityIndex) + ".5";
            case "date" -> "2026-12-14";
            case "datetime" -> "2026-12-14T10:30";
            case "uuid" -> "22222222-2222-4222-8222-222222222222";
            default -> "factory-e2e-updated-" + entityIndex + "-";
        };
    }

    private boolean routePathsEquivalent(String plannedPath, String declaredPath) {
        if (!nonblank(plannedPath) || !nonblank(declaredPath) || declaredPath.contains("?") || declaredPath.contains("#"))
            return false;
        String[] planned = plannedPath.split("/", -1);
        String[] declared = declaredPath.split("/", -1);
        if (planned.length != declared.length) return false;
        for (int index = 0; index < planned.length; index++) {
            String segment = planned[index];
            if (segment.startsWith("{") && segment.endsWith("}")) {
                if (declared[index].isBlank()) return false;
            } else if (!segment.equals(declared[index])) return false;
        }
        return true;
    }

    private TestAuthoringManifest completeMappedCriteriaCoverage(ImplementationPlan plan, TestAuthoringManifest manifest) {
        if (manifest == null || manifest.criteria() == null || manifest.tests() == null) return manifest;
        List<AuthoredTest> tests = new ArrayList<>(manifest.tests());
        List<CriterionDisposition> criteria = new ArrayList<>();
        for (CriterionDisposition disposition : manifest.criteria()) {
            if (disposition != null && "MANUAL".equals(disposition.disposition())
                    && tests.stream().anyMatch(test -> test != null && safe(test.criterionIds()).contains(disposition.criterionId()))) {
                criteria.add(new CriterionDisposition(disposition.criterionId(), "AUTOMATED", ""));
            } else {
                criteria.add(disposition);
            }
        }
        for (CriterionDisposition disposition : criteria) {
            if (disposition == null || !"AUTOMATED".equals(disposition.disposition())) continue;
            String criterionId = disposition.criterionId();
            if (tests.stream().anyMatch(test -> test != null && safe(test.criterionIds()).contains(criterionId))) continue;

            Set<String> criterionSources = plan.acceptanceCriteria().stream()
                    .filter(criterion -> criterionId.equals(criterion.id()))
                    .flatMap(criterion -> safe(criterion.sourceRequirementIds()).stream())
                    .collect(java.util.stream.Collectors.toSet());
            Set<String> candidatePaths = new LinkedHashSet<>();
            for (ImplementationPlan.Page page : plan.pages()) {
                boolean mappedToCriterion = safe(page.acceptanceCriterionIds()).contains(criterionId)
                        || safe(page.sourceRequirementIds()).stream().anyMatch(criterionSources::contains);
                if (!mappedToCriterion) continue;
                for (AuthoredTest test : tests) {
                    if (test != null && "FRONTEND_COMPONENT".equals(test.kind())
                            && safe(test.pageNames()).contains(page.name()))
                        candidatePaths.add(test.path());
                }
            }
            if (candidatePaths.isEmpty()) {
                for (ImplementationPlan.ApiOperation operation : plan.apiOperations()) {
                    boolean mappedToCriterion = safe(operation.acceptanceCriterionIds()).contains(criterionId)
                            || safe(operation.sourceRequirementIds()).stream().anyMatch(criterionSources::contains);
                    if (!mappedToCriterion) continue;
                    for (AuthoredTest test : tests) {
                        if (test == null) continue;
                        boolean apiTest = Set.of("BACKEND_INTEGRATION", "FRONTEND_API", "E2E").contains(test.kind());
                        boolean checksOperation = safe(test.apiChecks()).stream().anyMatch(check ->
                                operation.method().equalsIgnoreCase(check.method()) && operation.path().equals(check.path()));
                        if (apiTest && checksOperation) candidatePaths.add(test.path());
                    }
                }
            }
            if (candidatePaths.isEmpty()) continue;
            for (int index = 0; index < tests.size(); index++) {
                AuthoredTest test = tests.get(index);
                if (test == null || !candidatePaths.contains(test.path())) continue;
                tests.set(index, new AuthoredTest(test.path(), test.kind(), mergeRefs(test.criterionIds(), List.of(criterionId)),
                        test.pageNames(), test.apiChecks(), test.expectedInitialStatus(), test.contents()));
            }
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), criteria, tests);
    }

    private TestAuthoringManifest reconcileCriteria(ImplementationPlan plan, TestAuthoringManifest manifest) {
        if (manifest == null || manifest.criteria() == null || plan == null || plan.acceptanceCriteria() == null) {
            return manifest;
        }
        Map<String, List<CriterionDisposition>> supplied = new HashMap<>();
        for (CriterionDisposition disposition : manifest.criteria()) {
            if (disposition != null && nonblank(disposition.criterionId())) {
                supplied.computeIfAbsent(disposition.criterionId(), ignored -> new ArrayList<>()).add(disposition);
            }
        }
        Set<String> linkedCriteria = new HashSet<>();
        for (AuthoredTest test : safe(manifest.tests())) {
            if (test != null) linkedCriteria.addAll(safe(test.criterionIds()));
        }

        List<CriterionDisposition> reconciled = new ArrayList<>();
        for (ImplementationPlan.AcceptanceCriterion criterion : plan.acceptanceCriteria()) {
            if (criterion == null || !nonblank(criterion.id())) continue;
            List<CriterionDisposition> exact = supplied.getOrDefault(criterion.id(), List.of());
            CriterionDisposition manual = exact.stream()
                    .filter(disposition -> "MANUAL".equals(disposition.disposition()))
                    .findFirst().orElse(null);
            // A model's AUTOMATED label alone is not evidence that a test exists. Only
            // retain automated coverage when a test is actually linked, or when the
            // validated plan maps this criterion to an executable test target that
            // completeMappedCriteriaCoverage can attach to one.
            if (linkedCriteria.contains(criterion.id()) || hasMappedExecutableTest(plan, criterion, manifest.tests())) {
                reconciled.add(new CriterionDisposition(criterion.id(), "AUTOMATED", ""));
            } else if (manual != null) {
                reconciled.add(new CriterionDisposition(criterion.id(), "MANUAL", manual.reason()));
            } else {
                reconciled.add(new CriterionDisposition(criterion.id(), "MANUAL",
                        "No planned screen or API operation provides a direct test target for this criterion; human review is required."));
            }
        }
        return new TestAuthoringManifest(manifest.schemaVersion(), manifest.planSchemaVersion(), reconciled, manifest.tests());
    }

    private boolean hasMappedExecutableTest(ImplementationPlan plan, ImplementationPlan.AcceptanceCriterion criterion,
            List<AuthoredTest> tests) {
        Set<String> criterionSources = safe(criterion.sourceRequirementIds()).stream().collect(java.util.stream.Collectors.toSet());
        for (ImplementationPlan.Page page : safe(plan.pages())) {
            boolean mapped = safe(page.acceptanceCriterionIds()).contains(criterion.id())
                    || safe(page.sourceRequirementIds()).stream().anyMatch(criterionSources::contains);
            if (mapped && safe(tests).stream().anyMatch(test -> test != null && "FRONTEND_COMPONENT".equals(test.kind())
                    && safe(test.pageNames()).contains(page.name()))) return true;
        }
        for (ImplementationPlan.ApiOperation operation : safe(plan.apiOperations())) {
            boolean mapped = safe(operation.acceptanceCriterionIds()).contains(criterion.id())
                    || safe(operation.sourceRequirementIds()).stream().anyMatch(criterionSources::contains);
            if (!mapped) continue;
            boolean covered = safe(tests).stream().anyMatch(test -> test != null
                    && Set.of("BACKEND_INTEGRATION", "FRONTEND_API", "E2E").contains(test.kind())
                    && safe(test.apiChecks()).stream().anyMatch(check -> check != null
                            && operation.method().equalsIgnoreCase(check.method()) && operation.path().equals(check.path())));
            if (covered) return true;
        }
        return false;
    }

    private List<String> mergeRefs(List<String> existing, List<String> additions) {
        LinkedHashSet<String> merged = new LinkedHashSet<>(safe(existing));
        merged.addAll(additions);
        return List.copyOf(merged);
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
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
