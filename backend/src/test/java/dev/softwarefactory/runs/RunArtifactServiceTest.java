package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.server.ResponseStatusException;

class RunArtifactServiceTest {
    @TempDir Path temp;

    @Test
    void completedRunDownloadContainsProjectReadmeAndOnlySafeProjectFiles() throws Exception {
        try (HikariDataSource source=database("completed")) {
            JdbcTemplate db=new JdbcTemplate(source); schema(source); UUID id=seed(db,"COMPLETED");
            RunWorkspaceService workspaces=new RunWorkspaceService(temp.resolve("projects").toString());
            Path root=workspaces.workspaceFor(id);
            write(root,"backend/pom.xml","<project/>\n");write(root,"frontend/package.json","{}\n");write(root,"README.md","# Original project notes\n\nGenerated screens for readers.\n");
            write(root,".factory/quality-report.json","{\"status\":\"COMPLETED\",\"summary\":\"All required quality checks passed.\",\"checks\":[{\"name\":\"backend\",\"status\":\"PASS\",\"summary\":\"Backend tests passed.\"}]}");
            write(root,"backend/target/output.class","excluded build output");write(root,"frontend/node_modules/package/index.js","excluded dependency");write(root,".env","SECRET=value");write(root,".env.example","APP_MODE=local\n");write(root,"..\\escape.txt","must not enter zip");
            Path outside=temp.resolve("outside-secret.txt");Files.writeString(outside,"private");Files.createSymbolicLink(root.resolve("backend/outside.txt"),outside);
            RunArtifactService artifacts=new RunArtifactService(db,workspaces,new ObjectMapper());
            Map<String,Object> descriptor=artifacts.describe(id,"COMPLETED");
            assertEquals(true,descriptor.get("available"));
            byte[] archive=artifacts.download(id);
            Map<String,String> entries=entries(archive);
            assertTrue(entries.containsKey("backend/pom.xml"));assertTrue(entries.containsKey("frontend/package.json"));
            assertTrue(entries.containsKey(".env.example"));
            assertFalse(entries.containsKey(".factory/quality-report.json"));assertFalse(entries.containsKey("backend/target/output.class"));
            assertFalse(entries.containsKey("frontend/node_modules/package/index.js"));assertFalse(entries.containsKey(".env"));assertFalse(entries.containsKey("backend/outside.txt"));assertFalse(entries.containsKey("../escape.txt"));
            String readme=entries.get("README.md");
            assertTrue(readme.contains("Reading tracker"));assertTrue(readme.contains("All required quality checks passed."));
            assertTrue(readme.contains("Java 21"));assertTrue(readme.contains("mvn -f backend/pom.xml spring-boot:run"));
            assertTrue(readme.contains("npm ci"));assertTrue(readme.contains("npm run dev"));assertTrue(readme.contains("Original project notes"));
        }
    }

    @Test
    void failedRunCanDownloadItsPartialWorkspaceWithFailureStatus() throws Exception {
        try (HikariDataSource source=database("failed")) {
            JdbcTemplate db=new JdbcTemplate(source);schema(source);UUID id=seed(db,"FAILED");
            RunWorkspaceService workspaces=new RunWorkspaceService(temp.resolve("failed-projects").toString());
            write(workspaces.workspaceFor(id),"backend/src/main/java/App.java","class App {}\n");
            RunArtifactService artifacts=new RunArtifactService(db,workspaces,new ObjectMapper());
            assertEquals(true,artifacts.describe(id,"FAILED").get("available"));
            Map<String,String> entries=entries(artifacts.download(id));
            assertTrue(entries.containsKey("backend/src/main/java/App.java"));
            assertTrue(entries.get("README.md").contains("**NOT_REPORTED**"));
        }
    }

    @Test
    void browserEvidenceDownloadContainsReportAndFailureMediaWithoutEscapingWorkspace() throws Exception {
        try (HikariDataSource source=database("e2e-evidence")) {
            JdbcTemplate db=new JdbcTemplate(source);schema(source);UUID id=seed(db,"FAILED");
            RunWorkspaceService workspaces=new RunWorkspaceService(temp.resolve("e2e-projects").toString());
            Path root=workspaces.workspaceFor(id);
            write(root,".factory/app-e2e-results/report.json","{\"status\":\"failed\"}");
            write(root,".factory/app-e2e-results/test-results/failed/error-context.md","The search result button was missing.");
            Path outside=temp.resolve("private-e2e.txt");Files.writeString(outside,"must not leak");
            Files.createSymbolicLink(root.resolve(".factory/app-e2e-results/test-results/private.txt"),outside);
            RunArtifactService artifacts=new RunArtifactService(db,workspaces,new ObjectMapper());

            Map<String,String> entries=entries(artifacts.downloadAppE2EResults(id));

            assertEquals("{\"status\":\"failed\"}",entries.get("app-e2e-results/report.json"));
            assertEquals("The search result button was missing.",entries.get("app-e2e-results/test-results/failed/error-context.md"));
            assertFalse(entries.containsKey("app-e2e-results/test-results/private.txt"));
        }
    }

    @Test
    void browserEvidenceDownloadRejectsMissingRunOrMissingEvidence() throws Exception {
        try (HikariDataSource source=database("e2e-evidence-missing")) {
            JdbcTemplate db=new JdbcTemplate(source);schema(source);UUID id=seed(db,"COMPLETED");
            RunArtifactService artifacts=new RunArtifactService(db,
                    new RunWorkspaceService(temp.resolve("e2e-empty-projects").toString()),new ObjectMapper());
            ResponseStatusException missing=assertThrows(ResponseStatusException.class,
                    ()->artifacts.downloadAppE2EResults(id));
            assertEquals(HttpStatus.NOT_FOUND,missing.getStatusCode());
        }
    }

    @Test
    void downloadRejectsActiveUnknownAndDifferentRunWorkspaces() throws Exception {
        try (HikariDataSource source=database("states")) {
            JdbcTemplate db=new JdbcTemplate(source);schema(source);UUID active=seed(db,"RUNNING"),done=seed(db,"COMPLETED");
            RunWorkspaceService workspaces=new RunWorkspaceService(temp.resolve("state-projects").toString());
            write(workspaces.workspaceFor(done),"only-this-run.txt","correct artifact");
            RunArtifactService artifacts=new RunArtifactService(db,workspaces,new ObjectMapper());
            ResponseStatusException activeError=assertThrows(ResponseStatusException.class,()->artifacts.download(active));
            assertEquals(HttpStatus.CONFLICT,activeError.getStatusCode());
            Map<String,String> entries=entries(artifacts.download(done));
            assertTrue(entries.containsKey("only-this-run.txt"));
            UUID unknown=UUID.randomUUID();
            ResponseStatusException missing=assertThrows(ResponseStatusException.class,()->artifacts.download(unknown));
            assertEquals(HttpStatus.NOT_FOUND,missing.getStatusCode());
        }
    }

    @Test
    void refusesToPackageAWorkspaceSymlink() throws Exception {
        try (HikariDataSource source=database("symlink")) {
            JdbcTemplate db=new JdbcTemplate(source);schema(source);UUID id=seed(db,"FAILED");
            Path root=temp.resolve("linked-projects");Path outside=temp.resolve("outside-project");Files.createDirectories(root);Files.createDirectories(outside);Files.writeString(outside.resolve("secret.txt"),"do not include");Files.createSymbolicLink(root.resolve(id.toString()),outside);
            RunArtifactService artifacts=new RunArtifactService(db,new RunWorkspaceService(root.toString()),new ObjectMapper());
            assertEquals(false,artifacts.describe(id,"FAILED").get("available"));
            ResponseStatusException error=assertThrows(ResponseStatusException.class,()->artifacts.download(id));
            assertEquals(HttpStatus.NOT_FOUND,error.getStatusCode());
        }
    }

    private HikariDataSource database(String name) {
        HikariDataSource source=new HikariDataSource();source.setJdbcUrl("jdbc:h2:file:"+temp.resolve(name).toAbsolutePath());source.setUsername("sa");source.setPassword("");return source;
    }
    private void schema(HikariDataSource source) {new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);}
    private UUID seed(JdbcTemplate db,String status) {
        UUID session=UUID.randomUUID(),run=UUID.randomUUID();Timestamp now=Timestamp.from(Instant.now());
        db.update("INSERT INTO requirement_session(id,status,draft_json,version,created_at,updated_at) VALUES(?,'CONFIRMED',?,1,?,?)",session.toString(),"{\"appName\":\"Reading tracker\",\"purpose\":\"Track finished books.\"}",now,now);
        db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,1,?,?)",session.toString(),"{\"appName\":\"Reading tracker\",\"purpose\":\"Track finished books.\"}",now);
        db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,1,?)",UUID.randomUUID().toString(),session.toString(),now);
        db.update("INSERT INTO generation_run(id,session_id,version,workflow_id,status,created_at,updated_at) VALUES(?,?,1,?,?,?,?)",run.toString(),session.toString(),"factory-"+run,status,now,now);
        return run;
    }
    private void write(Path root,String relative,String content) throws Exception {Path path=root.resolve(relative);Files.createDirectories(path.getParent());Files.writeString(path,content);}
    private Map<String,String> entries(byte[] zip) throws Exception {
        Map<String,String> entries=new HashMap<>();
        try(ZipInputStream input=new ZipInputStream(new ByteArrayInputStream(zip),StandardCharsets.UTF_8)){java.util.zip.ZipEntry entry;while((entry=input.getNextEntry())!=null){assertFalse(entry.getName().startsWith("/"));assertFalse(Path.of(entry.getName()).normalize().startsWith(".."));entries.put(entry.getName(),new String(input.readAllBytes(),StandardCharsets.UTF_8));}}
        return entries;
    }
}
