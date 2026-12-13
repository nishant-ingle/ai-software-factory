package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.softwarefactory.planning.ImplementationPlan;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FrontendSourceValidatorTest {
    private final FrontendSourceValidator validator = new FrontendSourceValidator();
    private final FrontendApiClientWriter apiClients = new FrontendApiClientWriter(new com.fasterxml.jackson.databind.ObjectMapper());

    @Test
    void acceptsPlanDrivenResponsiveScreenWithContractClient() {
        var plan = GeneratedBookFrontendFixture.plan();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var contract = new dev.softwarefactory.backend.BackendApiContractWriter(json).create(plan);
        String apiClient = apiClients.create(contract);
        Map<String, String> factoryFiles = factoryFiles(plan, contract, apiClient);
        Map<String, String> app = GeneratedBookFrontendFixture.generatedFiles();
        var all = new java.util.LinkedHashMap<>(factoryFiles);
        all.putAll(app);

        assertDoesNotThrow(() -> validator.validateComplete(plan, all, app, apiClient, factoryFiles));
    }

    @Test
    void rejectsPathsOutsideProductionSourceAndSecretLikeContent() {
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new FrontendGeneration.GeneratedFile("backend/src/main/java/App.java", "class App {}"))));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new FrontendGeneration.GeneratedFile("frontend/src/Library.test.jsx", "it('test',()=>{});"))));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new FrontendGeneration.GeneratedFile("frontend/src/api.js", "export const api = {};"))));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new FrontendGeneration.GeneratedFile("frontend/src/Secret.jsx", "const key='sk-abcdefghijklmnopqrstuvwxyz0123456789';"))));
    }

    @Test
    void requiresEveryPlannedPageAndOperationPlusAccessibleUiStates() {
        var plan = GeneratedBookFrontendFixture.plan();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var contract = new dev.softwarefactory.backend.BackendApiContractWriter(json).create(plan);
        String apiClient = apiClients.create(contract);
        var factoryFiles = new java.util.LinkedHashMap<>(factoryFiles(plan, contract, apiClient));
        var all = new java.util.LinkedHashMap<>(factoryFiles);
        all.putAll(GeneratedBookFrontendFixture.generatedFiles());
        factoryFiles.put("frontend/src/crudConfig.js", factoryFiles.get("frontend/src/crudConfig.js")
                .replace("/api/books/{id}", "/api/books"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateComplete(plan, all,
                GeneratedBookFrontendFixture.generatedFiles(), apiClient, factoryFiles));
    }

    private Map<String, String> factoryFiles(ImplementationPlan plan, com.fasterxml.jackson.databind.JsonNode contract,
            String apiClient) {
        var files = new java.util.LinkedHashMap<>(new FrontendCrudScaffoldWriter(
                new com.fasterxml.jackson.databind.ObjectMapper()).create(plan, contract));
        files.put(FrontendSourceValidator.API_CLIENT, apiClient);
        return files;
    }
}
