package dev.softwarefactory.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.planning.ImplementationPlan.PlanAssumption;
import dev.softwarefactory.planning.ImplementationPlan.PlanDependency;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class PlannerAgent {
    private static final int MAX_CORRECTION_ATTEMPTS = 1;
    private static final Set<String> REQUIRED_ROOT_FIELDS = Set.of("schemaVersion", "appName", "purpose",
            "sourceRequirementIds", "entities", "apiOperations", "pages", "acceptanceCriteria", "assumptions",
            "unsupportedRequirements", "blockers", "dependencies");

    private final PlanningModel model;
    private final PlannerProfileLoader profiles;
    private final PlanValidator validator;
    private final ObjectMapper json;

    public PlannerAgent(PlanningModel model, PlannerProfileLoader profiles, PlanValidator validator, ObjectMapper json) {
        this.model = model;
        this.profiles = profiles;
        this.validator = validator;
        this.json = json;
    }

    public ImplementationPlan createPlan(RequirementDraft confirmedRequirements) {
        List<ImplementationPlan.SourceRequirement> sources = validator.sourceRequirements(confirmedRequirements);
        String profile = profiles.load();
        String systemPrompt = systemPrompt(profile);
        String userPrompt = userPrompt(confirmedRequirements, sources);
        String content = model.complete(systemPrompt, userPrompt);
        PlanningException validationFailure = null;
        for (int attempt = 0; attempt <= MAX_CORRECTION_ATTEMPTS; attempt++) {
            try {
                JsonNode output = json.readTree(content);
                validateShape(output);
                ImplementationPlan plan = json.readerFor(ImplementationPlan.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(output);
                plan = validator.completeSafeTraceabilityGaps(confirmedRequirements, plan);
                return validator.validate(confirmedRequirements, plan);
            } catch (PlanningException error) {
                if (error.retryable()) throw error;
                validationFailure = error;
            } catch (JsonProcessingException error) {
                validationFailure = new PlanningException(
                        "Planner returned invalid JSON or a plan that does not match schema version 1.0.", false, error);
            } catch (Exception error) {
                validationFailure = new PlanningException(
                        "Planner output could not be validated against schema version 1.0.", false, error);
            }
            if (attempt < MAX_CORRECTION_ATTEMPTS) {
                String repairSystem = systemPrompt + "\n\nCorrection pass: the previous plan failed validation. Correct every reported issue "
                        + "against the confirmed requirements and source catalogue. Preserve exact confirmed names, types, and IDs. "
                        + "Return the complete corrected JSON object only.";
                String repairPrompt = userPrompt + "\n\nPrevious invalid plan:\n" + content
                        + "\n\nValidation issue to fix:\n" + validationFailure.getMessage()
                        + "\nReturn a corrected complete plan. Do not explain the correction.";
                content = model.complete(repairSystem, repairPrompt);
            }
        }
        throw new PlanningException("Planner could not produce a valid plan after one correction attempt: "
                + validationFailure.getMessage(), false, validationFailure);
    }

    private String systemPrompt(String profile) {
        return profile + "\n\n" + "Planning rules:\n"
                + "- Treat the confirmed snapshot as the only source of truth. Preserve explicitly confirmed entity names and fields exactly. When no entity is provided, infer the smallest CRUD entity and scalar fields directly supported by the purpose, features, and screens. When an entity is provided without fields, preserve its name and infer only the smallest set of scalar fields directly supported by those same requirements. Cite only supplied source requirement IDs on inferred entities and fields. Do not infer unrelated data or features, and do not add assumptions the user did not confirm.\n"
                + "- Preserve the exact confirmed appName, entity/field names and types, field optionality, and assumption statements.\n"
                + "- Use source requirement IDs from the supplied catalogue exactly. Do not create IDs.\n"
                + "- Every confirmed entity, feature, and requested screen must map to relevant plan elements and acceptance criteria using its supplied source IDs.\n"
                + "- For a single confirmed selector screen backed by one entity, include that entity's exact entity:<name> source ID in the page and its selection acceptance criteria, even when the screen title does not repeat the entity name.\n"
                + "- For a read-only selector with a finite supported option list stated in the requirements, preserve every exact option name in its acceptance criteria. Do not silently rename, omit, or add options.\n"
                + "- Treat a nonempty confirmed screen list as exhaustive. For a single confirmed search screen, produce exactly one page. Put match details inside search results on that page; do not invent a separate detail, CRUD, or management page unless the user explicitly requested it.\n"
                + "- acceptanceCriterionIds must contain only IDs declared in acceptanceCriteria[].id. Never copy a sourceRequirementId such as screen:List books into acceptanceCriterionIds. Put source IDs only in sourceRequirementIds.\n"
                + "- A plan assumption must exactly repeat a confirmed assumption and cite its assumption source ID.\n"
                + "- Dependencies are optional metadata. Return an empty dependencies array unless the user explicitly confirmed a dependency; every listed dependency must cite the exact confirmed requirement ID. Do not list ordinary implementation choices such as the default local database.\n"
                + "- Report only positively requested needs outside the supported template in unsupportedRequirements with a reason and source IDs. Negative constraints such as 'no login', 'without external services', or 'do not include uploads' explicitly exclude those capabilities; they are not unsupported needs or blockers. Mark implementation blockers as blocking=true and repeat each in blockers. Do not silently drop positively requested unsupported needs.\n"
                + "- Supported template: Spring Boot REST JSON backend, React web UI, CRUD over confirmed entities and scalar fields for management apps, server-side validation, and local database persistence. Also support read-only catalog search when records are available through a collection GET: the frontend may rank loaded records locally by token and phrase overlap across confirmed scalar fields and display the top three; do not call an external service or invent API routes for this behavior.\n"
                + "- Also support a single-page read-only selector over records returned by a collection GET: map selectable options to that collection and page, and keep create/edit/delete controls off the user-facing selector. The frontend may react to a selected record locally; do not invent API routes for selection behavior.\n"
                + "- For a confirmed one-page read-only catalog search or selector that does not request record management, produce only one collection GET operation per entity. Do not add POST, item GET, PUT, or DELETE routes to the plan or OpenAPI contract; search and selection happen locally in the frontend over the loaded records. For an ordinary management app that requests create/edit/delete workflows, produce collection GET and POST plus item GET, PUT, and DELETE, using the same final identifier path and parameter name. Never add query strings or custom action routes to OpenAPI path keys.\n"
                + "- For catalog search or top-result recommendations over locally loaded records, map the feature to the collection GET operation and search page. Treat ranking as bounded local text matching over confirmed fields; do not report this supported case as a blocker or invent custom API routes. Report search needs that require external services, embeddings, live data, or behavior beyond local field matching as unsupported.\n"
                + "- Not supported in this MVP unless explicitly supplied by a future epic: authentication/authorization, payments, external service integrations, email/SMS/push notifications, real-time messaging, file upload/storage, background or scheduled jobs, multi-tenancy, and native mobile apps. Report requested unsupported capabilities instead of pretending they are covered.\n"
                + "- Return one JSON object only. No markdown fences or prose outside JSON. Include every field in the output contract; use empty arrays where there are no entries.\n"
                + "Output contract: {schemaVersion:string='1.0', appName:string, purpose:string, sourceRequirementIds:string[], entities:[{name:string,description:string,fields:[{name:string,type:string,optional:boolean,sourceRequirementIds:string[]}],sourceRequirementIds:string[]}], apiOperations:[{entity:string,operation:string,method:string,path:string,description:string,sourceRequirementIds:string[],acceptanceCriterionIds:string[]}], pages:[{name:string,description:string,sourceRequirementIds:string[],acceptanceCriterionIds:string[]}], acceptanceCriteria:[{id:string,description:string,sourceRequirementIds:string[]}], assumptions:[{statement:string,sourceRequirementIds:string[]}], unsupportedRequirements:[{requirement:string,reason:string,blocking:boolean,sourceRequirementIds:string[]}], blockers:string[], dependencies:[{description:string,sourceRequirementIds:string[]}]}.";
    }

    private String userPrompt(RequirementDraft requirements, List<ImplementationPlan.SourceRequirement> sources) {
        try {
            return "Confirmed requirements snapshot:\n" + json.writeValueAsString(requirements)
                    + "\n\nSource requirement catalogue (all IDs must be preserved in the plan):\n"
                    + json.writeValueAsString(sources);
        } catch (JsonProcessingException error) {
            throw new PlanningException("Confirmed requirements could not be encoded for planning.", false, error);
        }
    }

    private void validateShape(JsonNode output) {
        require(output != null && output.isObject(), "Planner must return a JSON object.");
        for (String field : REQUIRED_ROOT_FIELDS) require(output.has(field), "Planner output is missing required field '" + field + "'.");
        text(output, "schemaVersion", "plan");
        text(output, "appName", "plan");
        text(output, "purpose", "plan");
        array(output, "sourceRequirementIds", "plan");
        array(output, "entities", "plan");
        array(output, "apiOperations", "plan");
        array(output, "pages", "plan");
        array(output, "acceptanceCriteria", "plan");
        array(output, "assumptions", "plan");
        array(output, "unsupportedRequirements", "plan");
        array(output, "blockers", "plan");
        array(output, "dependencies", "plan");
        for (JsonNode entity : output.path("entities")) {
                object(entity, "entity"); text(entity, "name", "entity"); text(entity, "description", "entity");
            array(entity, "fields", "entity"); array(entity, "sourceRequirementIds", "entity");
            for (JsonNode field : entity.path("fields")) {
                object(field, "field"); text(field, "name", "field"); text(field, "type", "field"); bool(field, "optional", "field");
                array(field, "sourceRequirementIds", "field");
            }
        }
        for (JsonNode operation : output.path("apiOperations")) {
            object(operation, "API operation"); text(operation, "entity", "API operation"); text(operation, "operation", "API operation");
            text(operation, "method", "API operation"); text(operation, "path", "API operation"); text(operation, "description", "API operation");
            array(operation, "sourceRequirementIds", "API operation"); array(operation, "acceptanceCriterionIds", "API operation");
        }
        for (JsonNode page : output.path("pages")) {
            object(page, "page"); text(page, "name", "page"); text(page, "description", "page");
            array(page, "sourceRequirementIds", "page"); array(page, "acceptanceCriterionIds", "page");
        }
        for (JsonNode criterion : output.path("acceptanceCriteria")) {
            object(criterion, "acceptance criterion"); text(criterion, "id", "acceptance criterion");
            text(criterion, "description", "acceptance criterion"); array(criterion, "sourceRequirementIds", "acceptance criterion");
        }
        for (JsonNode assumption : output.path("assumptions")) {
            object(assumption, "assumption"); text(assumption, "statement", "assumption"); array(assumption, "sourceRequirementIds", "assumption");
        }
        for (JsonNode unsupported : output.path("unsupportedRequirements")) {
            object(unsupported, "unsupported requirement"); text(unsupported, "requirement", "unsupported requirement");
            text(unsupported, "reason", "unsupported requirement"); bool(unsupported, "blocking", "unsupported requirement");
            array(unsupported, "sourceRequirementIds", "unsupported requirement");
        }
        for (JsonNode blocker : output.path("blockers")) require(blocker.isTextual(), "Plan blockers must be strings.");
        for (JsonNode dependency : output.path("dependencies")) {
            object(dependency, "dependency"); text(dependency, "description", "dependency"); array(dependency, "sourceRequirementIds", "dependency");
        }
    }

    private void object(JsonNode parent, String name) {
        require(parent != null && parent.isObject(), "Every " + name + " must be a JSON object.");
    }

    private void text(JsonNode parent, String field, String owner) {
        require(parent.has(field) && parent.get(field).isTextual(), owner + " field '" + field + "' must be a string.");
    }

    private void array(JsonNode parent, String field, String owner) {
        require(parent.has(field) && parent.get(field).isArray(), owner + " field '" + field + "' must be an array.");
        for (JsonNode value : parent.get(field)) if (field.equals("sourceRequirementIds") || field.equals("acceptanceCriterionIds"))
            require(value.isTextual(), owner + " field '" + field + "' must contain only strings.");
    }

    private void bool(JsonNode parent, String field, String owner) {
        require(parent.has(field) && parent.get(field).isBoolean(), owner + " field '" + field + "' must be a boolean.");
    }

    private void require(boolean condition, String reason) {
        if (!condition) throw new PlanningException(reason, false);
    }
}
