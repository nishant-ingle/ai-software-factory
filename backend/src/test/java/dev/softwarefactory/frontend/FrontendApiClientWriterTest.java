package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendApiContractWriter;
import org.junit.jupiter.api.Test;

class FrontendApiClientWriterTest {
    private final ObjectMapper json = new ObjectMapper();
    private final FrontendApiClientWriter writer = new FrontendApiClientWriter(json);

    @Test
    void emitsOnlyTheSharedContractMethodsAndRoutesInStableOrder() {
        String client = writer.create(new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan()));

        assertTrue(client.contains("{\"method\":\"GET\",\"path\":\"/api/books\"}"));
        assertTrue(client.contains("{\"method\":\"POST\",\"path\":\"/api/books\"}"));
        assertTrue(client.contains("{\"method\":\"DELETE\",\"path\":\"/api/books/{id}\"}"));
        assertTrue(client.contains("{\"method\":\"GET\",\"path\":\"/api/books/{id}\"}"));
        assertTrue(client.contains("{\"method\":\"PUT\",\"path\":\"/api/books/{id}\"}"));
        assertTrue(client.contains("fieldErrors"));
        assertTrue(client.contains("encodeURIComponent"));
        assertEquals(client, writer.create(new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan())));
    }

    @Test
    void rejectsMalformedOrUnsupportedContracts() {
        assertThrows(IllegalArgumentException.class, () -> writer.create(json.createObjectNode()));
        var contract = new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan());
        contract.path("paths").withObject("/api/books").putObject("trace").put("operationId", "unsupported");
        assertThrows(IllegalArgumentException.class, () -> writer.create(contract));
    }
}
