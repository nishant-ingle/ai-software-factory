package dev.softwarefactory.runs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Packages only the generated project files belonging to one terminal run. */
@Service
public class RunArtifactService {
    private static final Set<String> EXCLUDED_DIRECTORIES = Set.of(".factory", ".git", "node_modules", "target", "dist");
    private final JdbcTemplate db;
    private final RunWorkspaceService workspaces;
    private final ObjectMapper json;

    public RunArtifactService(JdbcTemplate db, RunWorkspaceService workspaces, ObjectMapper json) {
        this.db=db; this.workspaces=workspaces; this.json=json;
    }

    public Map<String,Object> describe(UUID runId, String status) {
        boolean terminal = terminal(status);
        int fileCount = 0;
        Path workspace = workspaces.existingWorkspaceFor(runId).orElse(null);
        if (terminal && workspace != null) {
            try { fileCount = projectFiles(workspace).size(); }
            catch (IOException ignored) { fileCount = 0; }
        }
        return Map.of("available", fileCount > 0, "fileCount", fileCount,
                "downloadUrl", "/api/runs/" + runId + "/project.zip", "status", status);
    }

    public byte[] download(UUID runId) {
        Map<String,Object> run = runRow(runId);
        String status = String.valueOf(run.get("status"));
        if (!terminal(status)) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Project files are available after the generation run completes or fails.");
        Path workspace = workspaces.existingWorkspaceFor(runId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "No generated project files are available for this run."));
        try {
            List<Path> files = projectFiles(workspace);
            if (files.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No generated project files are available for this run.");
            String readme = readme(runId, run, workspace);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
                Set<String> names = new HashSet<>();
                addEntry(zip, names, "README.md", readme.getBytes(StandardCharsets.UTF_8));
                for (Path file : files) {
                    String name = archiveName(workspace.relativize(file));
                    if ("README.md".equals(name)) continue;
                    if (!names.add(name)) throw new IOException("Duplicate project archive entry.");
                    ZipEntry entry = new ZipEntry(name);
                    entry.setTime(0L);
                    zip.putNextEntry(entry);
                    copyNoFollow(file, zip);
                    zip.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("The generated project archive could not be created.", error);
        }
    }

    public byte[] downloadAppE2EResults(UUID runId) {
        runRow(runId);
        Path workspace = workspaces.existingWorkspaceFor(runId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "No generated-app browser evidence is available for this run."));
        Path factory = workspace.resolve(".factory").normalize();
        Path results = factory.resolve("app-e2e-results").normalize();
        if (!factory.startsWith(workspace) || !results.startsWith(workspace)
                || Files.isSymbolicLink(factory) || Files.isSymbolicLink(results) || !Files.isDirectory(results)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No generated-app browser evidence is available for this run.");
        }
        try {
            Path realResults = results.toRealPath();
            if (!realResults.startsWith(workspace.toRealPath())) throw new IOException("Browser evidence escaped the run workspace.");
            List<Path> files;
            try (var paths = Files.walk(realResults)) {
                files = paths.filter(path -> !path.equals(realResults) && !Files.isSymbolicLink(path))
                        .filter(Files::isRegularFile).sorted(Comparator.comparing(path -> realResults.relativize(path).toString()))
                        .toList();
            }
            if (files.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No generated-app browser evidence is available for this run.");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
                Set<String> names = new HashSet<>();
                for (Path file : files) {
                    String name = "app-e2e-results/" + realResults.relativize(file).toString().replace('\\', '/');
                    if (!safeArchivePath(Path.of(name)) || !names.add(name)) throw new IOException("Unsafe browser evidence archive path.");
                    ZipEntry entry = new ZipEntry(name); entry.setTime(0L); zip.putNextEntry(entry);
                    copyNoFollow(file, zip); zip.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Generated-app browser evidence could not be packaged.", error);
        }
    }

    private Map<String,Object> runRow(UUID runId) {
        return db.queryForList("SELECT r.status AS \"status\",s.draft_json AS \"draft_json\",r.session_id AS \"session_id\",r.version AS \"version\" FROM generation_run r JOIN requirement_session s ON s.id=r.session_id WHERE r.id=?", runId.toString())
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Generation run not found."));
    }

    private List<Path> projectFiles(Path root) throws IOException {
        Path realRoot = root.toRealPath();
        try (var paths = Files.walk(realRoot)) {
            return paths.filter(path -> !path.equals(realRoot))
                    .filter(path -> !Files.isDirectory(path))
                    .filter(path -> !Files.isSymbolicLink(path))
                    .filter(path -> Files.isRegularFile(path))
                    .filter(path -> included(realRoot.relativize(path)))
                    .filter(path -> safeArchivePath(realRoot.relativize(path)))
                    .filter(path -> path.toAbsolutePath().normalize().startsWith(realRoot))
                    .sorted(Comparator.comparing(path -> realRoot.relativize(path).toString().replace('\\', '/')))
                    .toList();
        }
    }

    private boolean included(Path relative) {
        for (Path part : relative) {
            String name = part.toString();
            if (EXCLUDED_DIRECTORIES.contains(name)) return false;
            if (name.equals(".env") || (name.startsWith(".env.") && !name.equals(".env.example"))) return false;
        }
        return true;
    }

    private String archiveName(Path relative) throws IOException {
        Path normalized = relative.normalize();
        if (!safeArchivePath(normalized)) throw new IOException("Unsafe project archive path.");
        return normalized.toString().replace('\\', '/');
    }

    private boolean safeArchivePath(Path relative) {
        if (relative.isAbsolute() || relative.getNameCount() == 0) return false;
        String portable = relative.toString().replace('\\', '/');
        if (portable.startsWith("/") || portable.matches("^[A-Za-z]:.*")) return false;
        for (String part : portable.split("/", -1)) if (part.equals("..") || part.isBlank()) return false;
        return true;
    }

    private InputStream openNoFollow(Path file) throws IOException {
        return Channels.newInputStream(Files.newByteChannel(file, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)));
    }

    private void copyNoFollow(Path file, ZipOutputStream zip) throws IOException {
        try (InputStream input = openNoFollow(file)) { input.transferTo(zip); }
    }

    private void addEntry(ZipOutputStream zip, Set<String> names, String name, byte[] contents) throws IOException {
        if (!names.add(name)) throw new IOException("Duplicate project archive entry.");
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(contents);
        zip.closeEntry();
    }

    private String readme(UUID runId, Map<String,Object> run, Path workspace) throws IOException {
        JsonNode draft = json.readTree(String.valueOf(run.get("draft_json")));
        String appName = text(draft, "appName", "Generated application");
        String purpose = text(draft, "purpose", "A project generated by Software Factory.");
        JsonNode report = qualityReport(workspace);
        String qualityStatus = report.path("status").asText("NOT_REPORTED");
        String qualitySummary = report.path("summary").asText("No final quality report was recorded.");
        StringBuilder output = new StringBuilder("# ").append(appName).append("\n\n")
                .append(purpose).append("\n\n")
                .append("Generated by Software Factory for run `").append(runId).append("`.\n\n")
                .append("## Quality outcome\n\n**").append(qualityStatus).append("** — ").append(qualitySummary).append("\n\n");
        JsonNode checks = report.path("checks");
        if (checks.isArray() && !checks.isEmpty()) {
            output.append("| Check | Status | Summary |\n|---|---|---|\n");
            for (JsonNode check : checks) output.append("| ").append(markdown(check.path("name").asText("check")))
                    .append(" | ").append(markdown(check.path("status").asText("NOT_RUN")))
                    .append(" | ").append(markdown(check.path("summary").asText("No result recorded."))).append(" |\n");
            output.append('\n');
        }
        output.append("## Prerequisites\n\n- Java 21\n- Apache Maven 3.9 or newer\n- Node.js 20 or newer with npm\n\n")
                .append("## Run the backend\n\nFrom this project directory:\n\n```bash\nmvn -f backend/pom.xml spring-boot:run\n```\n\n")
                .append("## Run the frontend\n\nIn a second terminal, from this project directory:\n\n```bash\ncd frontend\nnpm ci\nnpm run dev\n```\n\n")
                .append("The Vite development server proxies `/api` requests to the local Spring Boot backend.\n");
        Path projectReadme = workspace.resolve("README.md");
        if (Files.isRegularFile(projectReadme) && !Files.isSymbolicLink(projectReadme)) {
            String existing;
            try (InputStream input = openNoFollow(projectReadme)) { existing = new String(input.readAllBytes(), StandardCharsets.UTF_8); }
            if (!existing.isBlank()) output.append("\n---\n\n## Project notes\n\n").append(existing).append('\n');
        }
        return output.toString();
    }

    private JsonNode qualityReport(Path workspace) {
        Path report = workspace.resolve(".factory/quality-report.json").normalize();
        try {
            if (!report.startsWith(workspace) || Files.isSymbolicLink(workspace.resolve(".factory"))
                    || Files.isSymbolicLink(report) || !Files.isRegularFile(report)) return json.createObjectNode();
            return json.readTree(report.toFile());
        } catch (IOException ignored) { return json.createObjectNode(); }
    }

    private String text(JsonNode node, String field, String fallback) {
        String value = node.path(field).asText("").trim();
        return value.isBlank() ? fallback : value.replace('\n', ' ');
    }

    private String markdown(String value) { return value.replace("|", "\\|").replace("\n", " "); }
    private boolean terminal(String status) { return "COMPLETED".equals(status) || "FAILED".equals(status) || "NOT_DELIVERABLE".equals(status); }
}
