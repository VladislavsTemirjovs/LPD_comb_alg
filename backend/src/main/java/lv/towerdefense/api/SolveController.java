package lv.towerdefense.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * C1 — solver jobs (polling contract; no SSE in P0).
 * <pre>
 * POST /api/jobs               start   → 202 + JobStatus, Location: /api/jobs/{id}
 * GET  /api/jobs               list    → JobStatus[] (newest first)
 * GET  /api/jobs/{id}          status  → JobStatus   (poll e.g. every 0.5–1 s)
 * GET  /api/jobs/{id}/solution best    → SolutionReport of the best solution so far; 204 before the first one
 * GET  /api/jobs/{id}/analysis explain → LayoutEvaluation of the best solution (C2); 204 before the first one
 * POST /api/jobs/{id}/stop     stop    → 202 + JobStatus; phase becomes STOPPED when the solver has finished
 * </pre>
 * Errors: 400 {@code {"error", "details"}} for a bad request or invalid scenario, 404 for an unknown job.
 */
@RestController
@RequestMapping("/api/jobs")
public class SolveController {

    private final SolveJobService service;
    private final LayoutService layouts;

    public SolveController(SolveJobService service, LayoutService layouts) {
        this.service = service;
        this.layouts = layouts;
    }

    @PostMapping
    public ResponseEntity<JobStatus> start(@RequestBody SolveRequest request) {
        JobStatus s = service.start(request);
        return ResponseEntity.accepted().location(URI.create("/api/jobs/" + s.jobId())).body(s);
    }

    @GetMapping
    public List<JobStatus> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public JobStatus status(@PathVariable String id) {
        return service.status(id);
    }

    @GetMapping("/{id}/solution")
    public ResponseEntity<SolutionReport> solution(@PathVariable String id) {
        return service.best(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/{id}/analysis")
    public ResponseEntity<LayoutService.LayoutEvaluation> analysis(@PathVariable String id) {
        return service.bestPlan(id).map(layouts::explainSolved).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/stop")
    public ResponseEntity<JobStatus> stop(@PathVariable String id) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.stop(id));
    }
}
