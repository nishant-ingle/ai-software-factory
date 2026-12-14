package dev.softwarefactory.frontend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentModel;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.PlanningException;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Frontend implementation agent with an explicit role profile and a machine-validated file response. */
@Service
public class FrontendAgent {
    private static final int MAX_RESPONSE_ATTEMPTS = 2;

    private final AgentModel model;
    private final AgentProfileLoader profiles;
    private final ObjectMapper json;

    public FrontendAgent(AgentModel model, AgentProfileLoader profiles, ObjectMapper json) {
        this.model = model;
        this.profiles = profiles;
        this.json = json;
    }

    public FrontendGeneration generate(ImplementationPlan plan, JsonNode apiContract, Map<String, String> frontendTests,
            Map<String, String> existingGeneratedFiles, StageResult repairContext) {
        if (plan == null || !"1.0".equals(plan.schemaVersion()) || apiContract == null || frontendTests == null) {
            throw new FrontendAgentException("Frontend generation requires the validated E2B plan, shared API contract, and E3A frontend tests.", false);
        }
        String baseUserPrompt;
        try {
            baseUserPrompt = userPrompt(plan, apiContract, frontendTests, existingGeneratedFiles, repairContext);
        } catch (PlanningException error) {
            throw new FrontendAgentException(error.getMessage(), error.retryable(), error);
        } catch (FrontendAgentException error) {
            throw error;
        } catch (Exception error) {
            throw new FrontendAgentException("Frontend agent could not prepare the implementation request.", false, error);
        }

        String system;
        try {
            system = systemPrompt(profiles.load("frontend"));
        } catch (FrontendAgentException error) {
            throw error;
        } catch (Exception error) {
            throw new FrontendAgentException("Frontend agent could not prepare the implementation request.", false, error);
        }
        FrontendAgentException invalidResponse = null;
        String previousResponse = null;
        for (int attempt = 0; attempt < MAX_RESPONSE_ATTEMPTS; attempt++) {
            String response;
            try {
                String prompt = attempt == 0 ? baseUserPrompt : correctionPrompt(baseUserPrompt, previousResponse, invalidResponse);
                response = model.complete(system, prompt);
            } catch (PlanningException error) {
                throw new FrontendAgentException(error.getMessage(), error.retryable(), error);
            } catch (FrontendAgentException error) {
                throw error;
            } catch (Exception error) {
                throw new FrontendAgentException("Frontend agent could not prepare the implementation request.", false, error);
            }

            try {
                JsonNode root = json.readTree(response);
                if (root == null || !root.isObject() || !root.has("schemaVersion") || !root.get("schemaVersion").isTextual()
                        || !root.has("files") || !root.get("files").isArray()) {
                    throw new FrontendAgentException("Frontend agent response must contain schemaVersion and a files array.", false);
                }
                FrontendGeneration generation = json.readerFor(FrontendGeneration.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(root);
                if (!"1.0".equals(generation.schemaVersion())) {
                    throw new FrontendAgentException("Frontend agent returned an unsupported response schema.", false);
                }
                return generation;
            } catch (FrontendAgentException error) {
                invalidResponse = error;
            } catch (JsonProcessingException error) {
                invalidResponse = new FrontendAgentException("Frontend agent returned malformed JSON or unknown fields.", false, error);
            } catch (Exception error) {
                invalidResponse = new FrontendAgentException("Frontend agent output could not be validated against schema version 1.0.", false, error);
            }
            previousResponse = response;
        }
        throw invalidResponse;
    }

    private String correctionPrompt(String baseUserPrompt, String previousResponse, FrontendAgentException failure) {
        String previous = previousResponse == null ? "" : previousResponse.substring(0, Math.min(previousResponse.length(), 80_000));
        return baseUserPrompt + "\n\nYour previous response was rejected: " + failure.getMessage()
                + ". Return a corrected single JSON object with schemaVersion='1.0' and a files array. "
                + "Do not include markdown fences or commentary.\nPrevious response:\n" + previous;
    }

    private String systemPrompt(String profile) {
        return profile + "\n\nFrontend implementation protocol:\n"
                + "- Treat the validated plan and shared OpenAPI contract as the only source of truth. Implement every listed page and API operation; do not invent endpoints, entities, fields, or behaviors.\n"
                + "- The factory supplies frontend/src/api.js, crudConfig.js, CrudWorkspace.jsx, and CrudWorkspace.css. CrudWorkspace implements every planned CRUD API flow, including GET-by-ID, create/update, delete confirmation, loading/empty/error/validation states, and responsive accessible controls. Import and compose its CrudWorkspace component; do not reproduce the data workflows.\n"
                + "- Generate frontend/src/App.jsx as a distinctive, polished app shell for the planned pages. Import APP_CONFIG from './crudConfig.js' and CrudWorkspace from './CrudWorkspace.jsx'; render APP_CONFIG.pages (including each page name/description) and render <CrudWorkspace /> for the generated entity workspace.\n"
                + "- For a confirmed one-page read-only selector, APP_CONFIG.selectionOnly makes CrudWorkspace render accessible selection buttons from the backend collection GET without CRUD management controls. When APP_CONFIG.animatedSelection is true, CrudWorkspace also owns selected-item state, Clear, and the factory's reusable Three.js roaming scene. It dispatches 'factory:entity-selected' and 'factory:entity-cleared' browser events with the selected entity/record where relevant. Compose the scaffold and do not duplicate its selection controls or scene.\n"
                + "- Three.js is installed in the generated frontend template as 'three'. The animated-selector scene is factory-owned and uses local primitive geometry; use Three.js for other confirmed 3D views, without external model or image requests unless requirements allow them. Keep scene overlays pointer-transparent so UI controls remain operable. Do not edit package files or add dependencies.\n"
                + "- The app shell must use one semantic <main> landmark and a top-level <h1> so screen-reader users can identify the application and its page hierarchy.\n"
                + "- Generate React 19 JavaScript/JSX production source. Add presentation components/styles only below frontend/src/. If App.jsx imports a stylesheet, include that file in your response. Keep the existing main.jsx, package files, Vite config, factory-owned files, and all test files unchanged. Do not add dependencies.\n"
                + "- The test files in the input are read-only behavioral references. Never return a test or spec file, even as an unchanged copy. Return production UI source only.\n"
                + "- Preserve each field's optional flag. Do not require optional fields in the form or block submission when they are blank.\n"
                + "- Use semantic elements, visible labels or accessible names, keyboard-operable controls, and responsive CSS with a narrow-screen breakpoint. Keep messages concise and user-readable.\n"
                + "- Use the supplied prewritten frontend tests as the behavioral contract; do not modify tests. Do not include secrets.\n"
                + "- Return exactly one JSON object with schemaVersion='1.0' and files:[{path:string,contents:string}]. Include frontend/src/App.jsx and any changed presentation-only files below frontend/src/, excluding all factory-owned files and test files. No markdown fences or commentary.";
    }

    private String userPrompt(ImplementationPlan plan, JsonNode apiContract, Map<String, String> frontendTests,
            Map<String, String> existingGeneratedFiles, StageResult repairContext) {
        try {
            var input = json.createObjectNode();
            input.put("schemaVersion", "1.0");
            input.set("implementationPlan", json.valueToTree(plan));
            input.set("mandatoryUiOperationFlows", json.valueToTree(plan.apiOperations().stream().map(operation -> Map.of(
                    "method", operation.method(), "path", operation.path(), "operation", operation.operation(),
                    "description", operation.description(), "uiAction", uiAction(operation.method(), operation.path()))).toList()));
            input.put("frontendImplementationBoundary", "Generate the page shell and presentation. Factory-owned CrudWorkspace implements these routes and operational UI states.");
            input.set("openApiContract", apiContract);
            input.set("prewrittenFrontendTests", json.valueToTree(frontendTests));
            input.set("existingGeneratedFrontendFiles", json.valueToTree(
                    existingGeneratedFiles == null ? Map.of() : existingGeneratedFiles));
            if (repairContext != null) {
                var repair = input.putObject("repairContext");
                repair.put("summary", repairContext.summary());
                repair.put("failedCriterion", repairContext.failedCriterion());
            }
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(input);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new FrontendAgentException("Validated frontend inputs could not be encoded for the agent.", false, error);
        }
    }

    private String uiAction(String method, String path) {
        String verb = method.toUpperCase(java.util.Locale.ROOT);
        boolean detail = path.matches(".*\\{[^}]+}.*");
        return switch (verb) {
            case "GET" -> detail ? "fetch the selected item when opening edit or detail view" : "load and refresh the collection";
            case "POST" -> "create a new item from the form";
            case "PUT", "PATCH" -> "save edits to the selected item";
            case "DELETE" -> "remove the selected item only after user confirmation";
            default -> "perform the planned operation";
        };
    }
}
