package com.autox.moderation.transparency;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The « Transparence » page's figures (decision D9). Public. */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Transparency", description = "Yearly moderation figures. Public.")
@RestController
@RequestMapping("/api/v1/transparency")
public class TransparencyController {

    private final TransparencyReports reports;

    public TransparencyController(TransparencyReports reports) {
        this.reports = reports;
    }

    /**
     * @param years   every year the page can show, oldest first
     * @param figures the year asked for, or the latest
     */
    @Schema(name = "TransparencyPage")
    public record TransparencyPage(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Integer> years,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) TransparencyFigures figures) {
    }

    /** A year's figures, the latest year by default. 404 for a year the page does not cover. */
    @GetMapping
    public ResponseEntity<TransparencyPage> transparency(@RequestParam(required = false) Integer year) {
        List<Integer> years = reports.years();
        TransparencyFigures figures = reports.year(year == null ? years.get(years.size() - 1) : year);
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofMinutes(10)).cachePublic())
                .body(new TransparencyPage(years, figures));
    }
}
