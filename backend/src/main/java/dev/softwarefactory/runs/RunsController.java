package dev.softwarefactory.runs;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/runs")
public class RunsController {
    private final RunService runs;
    public RunsController(RunService runs) { this.runs=runs; }

    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> submit(@Valid @RequestBody SubmitRun request) {
        return runs.submit(request.sessionId(), request.version());
    }

    @GetMapping("/{id}")
    public Map<String,Object> get(@PathVariable UUID id) { return runs.get(id); }

    public record SubmitRun(@NotNull UUID sessionId, @Min(1) int version) {}
}
