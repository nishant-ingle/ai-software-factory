package dev.softwarefactory.runs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ReadOnlyCollectionPlanClassifier;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Starts the generated app pair locally and exercises a CRUD or read-only collection path. */
public class IntegrationCheckRunner {
    private static final Pattern ITEM_ROUTE = Pattern.compile("^(.+)/\\{([^{}]+)}$");
    private final ObjectMapper json;
    private final Duration timeout;

    public IntegrationCheckRunner(ObjectMapper json, Duration timeout) { this.json = json; this.timeout = timeout; }

    public CommandCheckRunner.CheckResult run(Path workspace) {
        long start = System.nanoTime();
        Process backend = null, frontend = null;
        List<String> log = new ArrayList<>();
        String command = "mvn spring-boot:run + npm run dev; contract-driven HTTP app smoke";
        try {
            Path root = workspace.toRealPath();
            Path evidence = root.resolve(".factory");
            if (Files.isSymbolicLink(evidence)) throw new IOException("Integration evidence directory is a symlink.");
            Files.createDirectories(evidence);
            Path backendDir = root.resolve("backend"), frontendDir = root.resolve("frontend");
            Path contractPath = root.resolve(".factory/api-contract.json");
            if (!Files.isDirectory(backendDir) || !Files.isDirectory(frontendDir) || !Files.isRegularFile(contractPath)) {
                return result(command, CommandCheckRunner.CheckStatus.NOT_RUN, -1, start, "Generated backend, frontend, or shared API contract is missing.");
            }
            JsonNode contract = json.readTree(contractPath.toFile());
            boolean readOnlyCollection = isReadOnlyCollectionPlan(root);
            Operations operations = readOnlyCollection ? readOnlyOperations(contract) : operations(contract);
            verifyFrontendClient(root, contract);
            int backendPort = freePort(), frontendPort = freePort();
            String isolatedDb = "jdbc:h2:mem:factory_quality_" + java.util.UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1";
            Path backendLog = evidence.resolve("integration-backend.log"), frontendLog = evidence.resolve("integration-frontend.log");
            ProcessBuilder backendBuilder = GeneratedProcessEnvironment.removeSecrets(
                    new ProcessBuilder("mvn", "-B", "spring-boot:run", "-Dspring-boot.run.arguments=--server.port=" + backendPort)
                            .directory(backendDir.toFile()).redirectErrorStream(true).redirectOutput(backendLog.toFile()));
            backendBuilder.environment().put("FACTORY_APP_DB_URL", isolatedDb);
            backend = backendBuilder.start();
            String backendBase = "http://127.0.0.1:" + backendPort;
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            await(client, URI.create(backendBase + "/api/health"), backend, log, "backend");
            frontend = GeneratedProcessEnvironment.removeSecrets(
                    new ProcessBuilder("npm", "run", "dev", "--", "--host", "127.0.0.1", "--port", String.valueOf(frontendPort))
                            .directory(frontendDir.toFile()).redirectErrorStream(true).redirectOutput(frontendLog.toFile())).start();
            awaitFrontend(frontend, frontendLog, frontendPort);
            log.add("Frontend Vite server reported ready on port " + frontendPort + "; its generated API operation manifest matches the shared contract.");
            if (readOnlyCollection) {
                exerciseReadOnlyCollectionWithFrontendClient(root, backendBase, operations, contract, log);
                log.add("Backend and frontend processes remained healthy during read-only collection verification.");
            } else {
                exerciseCrudWithFrontendClient(root, backendBase, operations, contract, log);
                log.add("Backend and frontend processes remained healthy during CRUD verification.");
            }
            log.add("Service logs: .factory/integration-backend.log and .factory/integration-frontend.log");
            return result(command, CommandCheckRunner.CheckStatus.PASS, 0, start, String.join("\n", log));
        } catch (Exception error) {
            try { Path p = workspace.toAbsolutePath().normalize().resolve(".factory/integration-frontend.log");
                if (Files.isRegularFile(p)) log.add("Frontend log: " + tail(p)); } catch (Exception ignored) {}
            log.add(error.getClass().getSimpleName() + ": " + error.getMessage());
            return result(command, CommandCheckRunner.CheckStatus.FAIL, -1, start, String.join("\n", log));
        } finally {
            stop(frontend); stop(backend);
        }
    }

    private Operations operations(JsonNode contract) throws IOException {
        JsonNode paths = contract.path("paths");
        if (!"3.0.3".equals(contract.path("openapi").asText()) || !paths.isObject()) throw new IOException("Shared OpenAPI contract is invalid.");
        for (var path : paths.properties()) {
            JsonNode ops = path.getValue();
            if (ops.has("post") && ops.has("get")) {
                for (var itemPath : paths.properties()) {
                    Matcher route = ITEM_ROUTE.matcher(itemPath.getKey());
                    if (route.matches() && route.group(1).equals(path.getKey())) {
                        JsonNode itemOps = itemPath.getValue();
                        if (itemOps.has("get") && itemOps.has("put") && itemOps.has("delete"))
                            return new Operations(path.getKey(), itemPath.getKey(), route.group(2),
                                    ops.path("post").path("requestBody").path("content").path("application/json").path("schema").path("$ref").asText());
                    }
                }
            }
        }
        throw new IOException("API contract has no complete collection and item CRUD route set.");
    }

    private Operations readOnlyOperations(JsonNode contract) throws IOException {
        JsonNode paths = contract.path("paths");
        if (!"3.0.3".equals(contract.path("openapi").asText()) || !paths.isObject()) {
            throw new IOException("Shared OpenAPI contract is invalid.");
        }
        String collection = null;
        for (var path : paths.properties()) {
            JsonNode pathOperations = path.getValue();
            if (pathOperations.size() != 1 || !pathOperations.has("get") || path.getKey().contains("{")) {
                throw new IOException("Read-only search and selector contracts may contain only one collection GET operation.");
            }
            if (collection != null) throw new IOException("Read-only search and selector contracts must expose one collection route.");
            collection = path.getKey();
        }
        if (collection == null) throw new IOException("Read-only contract has no collection GET operation.");
        return new Operations(collection, "", "", "");
    }

    private boolean isReadOnlyCollectionPlan(Path root) throws IOException {
        Path planPath = root.resolve(".factory/plan.json");
        if (!Files.isRegularFile(planPath)) return false;
        return isReadOnlyCollectionPlan(json.readTree(planPath.toFile()));
    }

    static boolean isReadOnlyCollectionPlan(JsonNode plan) {
        return ReadOnlyCollectionPlanClassifier.matches(plan);
    }

    static String owner(String log) {
        String value = log == null ? "" : log.toLowerCase(java.util.Locale.ROOT);
        if (value.contains("backend:") || value.contains("backend readiness")
                || value.contains("backend process exited") || value.contains("backend returned http 5")
                || value.contains("bad sql grammar") || value.contains("table not found")) return "BACKEND";
        if (value.contains("frontend api client operation manifest")
                || value.contains("generated frontend api client is missing")
                || value.contains("frontend source") || value.contains("vite server reported")) return "FRONTEND";
        return null;
    }

    private void verifyFrontendClient(Path root, JsonNode contract) throws IOException {
        Path apiClient = root.resolve("frontend/src/api.js");
        if (!Files.isRegularFile(apiClient)) throw new IOException("Generated frontend API client is missing.");
        String source = Files.readString(apiClient);
        String marker = "const CONTRACT_OPERATIONS = ";
        int markerIndex = source.indexOf(marker);
        if (markerIndex < 0) throw new IOException("Frontend API client operation manifest is missing.");
        int start = markerIndex + marker.length();
        int end = source.indexOf(";", start);
        if (end < start) throw new IOException("Frontend API client operation manifest is malformed.");
        JsonNode clientOperations = json.readTree(source.substring(start, end));
        var expected = new java.util.TreeSet<String>();
        var actual = new java.util.TreeSet<String>();
        contract.path("paths").properties().forEach(path -> path.getValue().properties().forEach(method ->
                expected.add(method.getKey().toUpperCase(java.util.Locale.ROOT) + " " + path.getKey())));
        clientOperations.forEach(operation -> actual.add(operation.path("method").asText() + " " + operation.path("path").asText()));
        if (!actual.equals(expected)) throw new IOException("Frontend API client operations differ from the shared OpenAPI contract.");
    }

    private void exerciseCrudWithFrontendClient(Path root, String base, Operations ops, JsonNode contract, List<String> log) throws Exception {
        String schemaName = ops.schemaRef.substring(ops.schemaRef.lastIndexOf('/') + 1);
        JsonNode schema = contract.path("components").path("schemas").path(schemaName);
        JsonNode properties = schema.path("properties");
        if (!properties.isObject() || properties.isEmpty()) throw new IOException("Create request schema contains no fields.");
        var payload = json.createObjectNode();
        properties.fields().forEachRemaining(field -> payload.set(field.getKey(), sampleValue(field.getKey(), field.getValue(), false)));
        JsonNode paths = contract.path("paths");
        var clientOperations = new java.util.TreeSet<String>();
        paths.properties().forEach(path -> path.getValue().properties().forEach(method -> clientOperations.add(method.getKey().toUpperCase(java.util.Locale.ROOT) + " " + path.getKey())));
        var updated = json.createObjectNode();
        properties.fields().forEachRemaining(field -> updated.set(field.getKey(), sampleValue(field.getKey(), field.getValue(), true)));
        String program = """
                import { readFile } from 'node:fs/promises';
                const api = await import('./integration-api-client.mjs');
                const ops = JSON.parse(process.env.FACTORY_QUALITY_OPERATIONS);
                const [collection, itemTemplate, body, updated] = JSON.parse(process.env.FACTORY_QUALITY_CASE);
                const call = (method,path,options = {}) => api.apiRequest(method,path,options);
                if (JSON.stringify(api.API_OPERATIONS.map(x => x.method + ' ' + x.path).sort()) !== JSON.stringify(ops)) throw new Error('Frontend API client manifest differs from OpenAPI.');
                const created = await call('POST', collection, {body});
                if (!created?.id) throw new Error('create did not return id');
                const itemParams = {pathParams: {[process.env.FACTORY_QUALITY_ID_PARAMETER]: created.id}};
                await call('GET', collection); await call('GET', itemTemplate, itemParams); await call('PUT', itemTemplate, {...itemParams, body: updated}); await call('DELETE', itemTemplate, itemParams);
                try { await call('GET', itemTemplate, itemParams); throw new Error('deleted resource remained readable'); }
                catch (error) { if (error.status !== 404) throw error; }
                console.log('frontend api client CRUD journey passed');
                """;
        Path smoke = root.resolve(".factory/integration-api-smoke.mjs");
        String apiSource = Files.readString(root.resolve("frontend/src/api.js"))
                .replace("import.meta.env.VITE_API_BASE_URL ?? ''", json.writeValueAsString(base));
        Files.writeString(root.resolve(".factory/integration-api-client.mjs"), apiSource);
        Files.writeString(smoke, program);
        ProcessBuilder builder = GeneratedProcessEnvironment.removeSecrets(
                new ProcessBuilder("node", smoke.toString()).directory(root.resolve(".factory").toFile()).redirectErrorStream(true));
        builder.environment().put("FACTORY_QUALITY_OPERATIONS", json.writeValueAsString(clientOperations));
        builder.environment().put("FACTORY_QUALITY_CASE", json.writeValueAsString(List.of(ops.collection, ops.item, payload, updated)));
        builder.environment().put("FACTORY_QUALITY_ID_PARAMETER", ops.idParameter);
        Process process = builder.start();
        CompletableFutureCapture capture = new CompletableFutureCapture(process);
        boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) stop(process);
        String output = capture.read();
        if (!finished || process.exitValue() != 0) throw new IOException("Frontend API client CRUD smoke failed: " + output);
        log.add(output.trim() + " against backend with isolated in-memory H2 data.");
    }

    private void exerciseReadOnlyCollectionWithFrontendClient(Path root, String base, Operations ops,
            JsonNode contract, List<String> log) throws Exception {
        var clientOperations = new java.util.TreeSet<String>();
        contract.path("paths").properties().forEach(path -> path.getValue().properties().forEach(method ->
                clientOperations.add(method.getKey().toUpperCase(java.util.Locale.ROOT) + " " + path.getKey())));
        String program = """
                const api = await import('./integration-api-client.mjs');
                const operations = JSON.parse(process.env.FACTORY_QUALITY_OPERATIONS);
                const collection = process.env.FACTORY_QUALITY_COLLECTION;
                if (JSON.stringify(api.API_OPERATIONS.map(x => x.method + ' ' + x.path).sort()) !== JSON.stringify(operations))
                  throw new Error('Frontend API client manifest differs from OpenAPI.');
                const records = await api.apiRequest('GET', collection);
                if (!Array.isArray(records) || records.length === 0)
                  throw new Error('BACKEND: read-only collection GET must return a non-empty local list.');
                console.log('frontend api client read-only collection journey passed');
                """;
        Path smoke = root.resolve(".factory/integration-api-smoke.mjs");
        String apiSource = Files.readString(root.resolve("frontend/src/api.js"))
                .replace("import.meta.env.VITE_API_BASE_URL ?? ''", json.writeValueAsString(base));
        Files.writeString(root.resolve(".factory/integration-api-client.mjs"), apiSource);
        Files.writeString(smoke, program);
        ProcessBuilder builder = GeneratedProcessEnvironment.removeSecrets(
                new ProcessBuilder("node", smoke.toString()).directory(root.resolve(".factory").toFile()).redirectErrorStream(true));
        builder.environment().put("FACTORY_QUALITY_OPERATIONS", json.writeValueAsString(clientOperations));
        builder.environment().put("FACTORY_QUALITY_COLLECTION", ops.collection);
        Process process = builder.start();
        CompletableFutureCapture capture = new CompletableFutureCapture(process);
        boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) stop(process);
        String output = capture.read();
        if (!finished || process.exitValue() != 0) throw new IOException("Frontend API client read-only smoke failed: " + output);
        log.add(output.trim() + " against backend with isolated in-memory H2 data.");
    }

    JsonNode sampleValue(String fieldName, JsonNode schema, boolean updated) {
        String type = schema.path("type").asText();
        String format = schema.path("format").asText();
        return switch (type) {
            case "integer" -> json.getNodeFactory().numberNode(updated ? 18 : 17);
            case "number" -> json.getNodeFactory().numberNode(updated ? 18.5 : 17.5);
            case "boolean" -> json.getNodeFactory().booleanNode(!updated);
            case "string" -> json.getNodeFactory().textNode(switch (format) {
                // Generated datetime fields are LocalDateTime, so the API expects no UTC suffix.
                case "date-time" -> updated ? "2025-01-15T13:30:00" : "2025-01-15T12:30:00";
                case "date" -> updated ? "2025-01-16" : "2025-01-15";
                case "uuid" -> updated ? "00000000-0000-4000-8000-000000000002" : "00000000-0000-4000-8000-000000000001";
                case "email" -> updated ? "factory-quality-updated@example.test" : "factory-quality@example.test";
                case "uri", "url" -> updated ? "https://example.test/quality-updated" : "https://example.test/quality";
                case "time" -> updated ? "13:30:00" : "12:30:00";
                default -> "factory-quality-" + fieldName + (updated ? "-updated" : "");
            });
            default -> json.getNodeFactory().textNode("factory-quality-" + fieldName + (updated ? "-updated" : ""));
        };
    }

    private static class CompletableFutureCapture {
        private final Process process;
        private final java.util.concurrent.CompletableFuture<String> output;
        CompletableFutureCapture(Process process) { this.process = process; this.output = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return new String(process.getInputStream().readNBytes(16_000), StandardCharsets.UTF_8); }
            catch (IOException error) { return error.getMessage(); }
        }); }
        String read() { try { return output.get(2, TimeUnit.SECONDS); } catch (Exception error) { return "[smoke output unavailable]"; } }
    }
    private void await(HttpClient client, URI uri, Process process, List<String> log, String name) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        String lastError = "no response";
        while (System.nanoTime() < deadline && process.isAlive()) {
            try { var response = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() < 500) { log.add(name + " ready at " + uri); return; }
                lastError = "HTTP " + response.statusCode();
            } catch (Exception error) { lastError = error.getClass().getSimpleName() + ": " + error.getMessage(); Thread.sleep(250); }
        }
        throw new IOException(name + " readiness timed out or process exited (alive=" + process.isAlive() + ", last=" + lastError + ").");
    }
    private void awaitFrontend(Process process, Path log, int port) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline && process.isAlive()) {
            String contents = tail(log);
            if (contents.contains("VITE v") && contents.contains("http://127.0.0.1:" + port + "/")) return;
            Thread.sleep(200);
        }
        throw new IOException("frontend readiness timed out or process exited: " + tail(log));
    }
    private int freePort() throws IOException { try (ServerSocket socket = new ServerSocket(0)) { return socket.getLocalPort(); } }
    private String tail(Path path) {
        try { String value = Files.readString(path); return value.substring(Math.max(0, value.length() - 12_000)); }
        catch (IOException ignored) { return "[service log unavailable]"; }
    }
    private java.util.concurrent.CompletableFuture<byte[]> drain(Process process) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try (var in = process.getInputStream(); var out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int count;
                while ((count = in.read(buffer)) >= 0) if (out.size() < 24_000) out.write(buffer, 0, Math.min(count, 24_000 - out.size()));
                return out.toByteArray();
            } catch (IOException ignored) { return new byte[0]; }
        });
    }
    private List<String> output(java.util.concurrent.CompletableFuture<byte[]> future, String name) {
        try { String value = new String(future.get(1, TimeUnit.SECONDS), StandardCharsets.UTF_8); return value.isBlank() ? List.of() : List.of(name + " output:\n" + value); }
        catch (Exception ignored) { return List.of(name + " output unavailable"); }
    }
    private void stop(Process process) { if (process != null) { process.descendants().forEach(ProcessHandle::destroyForcibly); process.destroyForcibly(); } }
    private CommandCheckRunner.CheckResult result(String command, CommandCheckRunner.CheckStatus status, int exit, long start, String detail) {
        return new CommandCheckRunner.CheckResult("integration", "QUALITY", command, status, exit,
                Duration.ofNanos(System.nanoTime() - start).toMillis(), detail, detail.length() > 32_000,
                status == CommandCheckRunner.CheckStatus.PASS ? "Backend/frontend contract smoke passed" : detail.substring(0, Math.min(500, detail.length())));
    }
    private record Operations(String collection, String item, String idParameter, String schemaRef) {}
}
