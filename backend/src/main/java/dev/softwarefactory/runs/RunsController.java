package dev.softwarefactory.runs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ContentDisposition;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/runs")
public class RunsController {
    private final RunService runs;
    private final RunArtifactService artifacts;
    public RunsController(RunService runs, RunArtifactService artifacts) { this.runs=runs; this.artifacts=artifacts; }

    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> submit(@Valid @RequestBody SubmitRun request) {
        return runs.submit(request.sessionId(), request.version());
    }

    @GetMapping("/{id}")
    public Map<String,Object> get(@PathVariable UUID id) {
        Map<String,Object> result = new HashMap<>(runs.get(id));
        Map<?,?> run = (Map<?,?>) result.get("run");
        result.put("artifact", artifacts.describe(id, String.valueOf(run.get("status"))));
        return result;
    }

    @GetMapping(value="/{id}/project.zip", produces="application/zip")
    public ResponseEntity<byte[]> download(@PathVariable UUID id) {
        byte[] archive = artifacts.download(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        headers.setContentDisposition(ContentDisposition.attachment().filename("software-factory-" + id + ".zip").build());
        headers.setContentLength(archive.length);
        return new ResponseEntity<>(archive, headers, HttpStatus.OK);
    }

    @GetMapping(value="/{id}/app-e2e-results.zip", produces="application/zip")
    public ResponseEntity<byte[]> downloadAppE2EResults(@PathVariable UUID id) {
        byte[] archive = artifacts.downloadAppE2EResults(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        headers.setContentDisposition(ContentDisposition.attachment().filename("software-factory-e2e-results-" + id + ".zip").build());
        headers.setContentLength(archive.length);
        return new ResponseEntity<>(archive, headers, HttpStatus.OK);
    }

    public record SubmitRun(@NotNull UUID sessionId, @Min(1) int version) {}
}
