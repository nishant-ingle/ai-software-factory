package dev.softwarefactory.frontend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Writes the browser API helper directly from the shared OpenAPI paths. */
@Component
public class FrontendApiClientWriter {
    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");
    private final ObjectMapper json;

    public FrontendApiClientWriter(ObjectMapper json) {
        this.json = json;
    }

    public String create(JsonNode contract) {
        if (contract == null || !"3.0.3".equals(contract.path("openapi").asText())
                || !contract.path("paths").isObject() || contract.path("paths").isEmpty()) {
            throw new IllegalArgumentException("Frontend generation requires a valid shared OpenAPI paths object.");
        }
        List<Operation> operations = new ArrayList<>();
        contract.path("paths").fields().forEachRemaining(path -> {
            if (!path.getValue().isObject() || !path.getKey().startsWith("/api/") || path.getKey().contains("..")) {
                throw new IllegalArgumentException("OpenAPI contract contains an unsupported frontend path.");
            }
            path.getValue().fields().forEachRemaining(method -> {
                String lower = method.getKey().toLowerCase(Locale.ROOT);
                if (!METHODS.contains(lower) || !method.getValue().isObject()) {
                    throw new IllegalArgumentException("OpenAPI contract contains an unsupported frontend operation.");
                }
                operations.add(new Operation(lower.toUpperCase(Locale.ROOT), path.getKey()));
            });
        });
        operations.sort(Comparator.comparing(Operation::path).thenComparing(Operation::method));
        if (operations.isEmpty()) throw new IllegalArgumentException("The API contract has no supported operations.");
        try {
            return source(json.writeValueAsString(operations));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Frontend API operation list could not be serialized.", error);
        }
    }

    private String source(String operations) {
        return """
                const CONTRACT_OPERATIONS = %s;

                export const API_OPERATIONS = Object.freeze(CONTRACT_OPERATIONS.map((operation) => Object.freeze(operation)));
                const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\\/+$/, '');

                export class ApiError extends Error {
                  constructor(message, status, fieldErrors = {}) {
                    super(message);
                    this.name = 'ApiError';
                    this.status = status;
                    this.fieldErrors = fieldErrors;
                  }
                }

                export async function apiRequest(method, path, { pathParams = {}, body, signal } = {}) {
                  const verb = String(method).toUpperCase();
                  const operation = API_OPERATIONS.find((item) => item.method === verb && item.path === path);
                  if (!operation) throw new Error(`Unplanned API operation: ${verb} ${path}`);

                  const resolvedPath = path.replace(/\\{([^}]+)\\}/g, (_match, name) => {
                    if (pathParams[name] === undefined || pathParams[name] === null) {
                      throw new Error(`Missing path parameter: ${name}`);
                    }
                    return encodeURIComponent(String(pathParams[name]));
                  });
                  const headers = {};
                  const request = { method: verb, headers, signal };
                  if (body !== undefined) {
                    headers['Content-Type'] = 'application/json';
                    request.body = JSON.stringify(body);
                  }
                  const response = await fetch(`${API_BASE_URL}${resolvedPath}`, request);
                  if (response.status === 204) return undefined;
                  const text = await response.text();
                  let payload = text;
                  if (text) {
                    try { payload = JSON.parse(text); } catch { /* preserve non-JSON error text */ }
                  }
                  if (!response.ok) {
                    const message = payload && typeof payload === 'object' && payload.message
                      ? payload.message : `Request failed (${response.status})`;
                    const fieldErrors = payload && typeof payload === 'object' && payload.fieldErrors
                      ? payload.fieldErrors : {};
                    throw new ApiError(message, response.status, fieldErrors);
                  }
                  return payload;
                }
                """.formatted(operations);
    }

    private record Operation(String method, String path) {}
}
