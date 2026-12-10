package com.autox.listing.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ListingReportReasonLabelsTest {

    @Test
    @DisplayName("the acknowledgement words a report's reason as the report form does")
    void sameAsTheForm() throws Exception {
        JsonNode labels = new ObjectMapper().readTree(Files.readString(Path.of("..", "frontend", "labels.fr.json")))
                .at("/enums/ListingReportReason");
        for (ListingReportReason reason : ListingReportReason.values()) {
            assertThat(ListingReportService.REASONS.get(reason)).as(reason.name()).isEqualTo(labels.get(reason.name()).asText());
        }
    }
}
