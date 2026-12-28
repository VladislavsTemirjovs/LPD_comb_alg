package lv.towerdefense.api;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * C2 — synchronous evaluation of a given layout: score explanation ({@code /api/evaluate}) and the independent battle
 * simulation ({@code /api/simulate}). Both are cheap compared with solving (no search), so they answer directly.
 */
@RestController
@RequestMapping("/api")
public class LayoutController {

    private final LayoutService layouts;

    public LayoutController(LayoutService layouts) {
        this.layouts = layouts;
    }

    @PostMapping("/evaluate")
    public LayoutService.LayoutEvaluation evaluate(@RequestBody LayoutService.LayoutRequest request) {
        return layouts.evaluate(request);
    }

    @PostMapping("/simulate")
    public LayoutService.SimulationResponse simulate(@RequestBody LayoutService.SimulateRequest request) {
        return layouts.simulate(request);
    }
}
