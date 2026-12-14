package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

class FrontendCrudScaffoldWriterTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void createsReadOnlyAccessibleSelectorForAConfirmedSinglePageChoiceFlow() throws Exception {
        List<String> entitySource = List.of("entity:SupportedFigure");
        ImplementationPlan plan = new ImplementationPlan("1.0", "Critter Parade", "A playful figure selector", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("SupportedFigure", "A supported figure",
                        List.of(new ImplementationPlan.PlannedField("name", "string", List.of("field:SupportedFigure.name"))), entitySource)),
                List.of(new ImplementationPlan.ApiOperation("SupportedFigure", "List supported figures", "GET",
                        "/api/supported-figures", "Return the supported figures", entitySource, List.of("AC-SELECT"))),
                List.of(new ImplementationPlan.Page("Figure Selector", "Single screen to choose a supported 3D figure.",
                        entitySource, List.of("AC-SELECT"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-SELECT",
                        "Choose Horse, Dog, or Cat and watch the selected 3D figure roam; Clear stops the figure.", entitySource)),
                List.of(), List.of(), List.of(), List.of());
        var contract = new BackendApiContractWriter(json).create(plan);

        var files = new FrontendCrudScaffoldWriter(json).create(plan, contract);

        String config = files.get("frontend/src/crudConfig.js");
        String workspace = files.get("frontend/src/CrudWorkspace.jsx");
        assertTrue(config.contains("\"selectionOnly\":true"));
        assertTrue(config.contains("\"animatedSelection\":true"));
        assertTrue(workspace.contains("factory:entity-selected"));
        assertTrue(workspace.contains("Supported figures"));
        assertTrue(workspace.contains("Choose ${String(record[nameField.name]"));
        assertTrue(workspace.contains("FigureWanderer"));
        assertTrue(workspace.contains("factory:entity-cleared"));
        assertTrue(workspace.contains(">Clear</button>"));
        assertTrue(files.get("frontend/src/FigureWanderer.jsx").contains("new THREE.WebGLRenderer"));
        assertTrue(files.get("frontend/src/FigureWanderer.jsx").contains("requestAnimationFrame"));
        assertTrue(!files.get("frontend/src/FigureWanderer.jsx").contains("forceContextLoss"),
                "React StrictMode remounts effects in development; disposing must leave the reusable context available.");
    }

    @Test
    void keepsSelectionModeDisabledForTheStandardCrudPlan() throws Exception {
        ImplementationPlan plan = GeneratedBookFrontendFixture.plan();
        var contract = new BackendApiContractWriter(json).create(plan);

        var files = new FrontendCrudScaffoldWriter(json).create(plan, contract);

        assertTrue(files.get("frontend/src/crudConfig.js").contains("\"selectionOnly\":false"));
        assertTrue(files.get("frontend/src/crudConfig.js").contains("\"animatedSelection\":false"));
        assertTrue(!files.containsKey("frontend/src/FigureWanderer.jsx"));
        assertTrue(!files.get("frontend/src/CrudWorkspace.jsx").contains("FigureWanderer"));
    }
}
