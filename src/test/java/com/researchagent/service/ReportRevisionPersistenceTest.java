package com.researchagent.service;

import com.researchagent.entity.ReportEntity;
import com.researchagent.model.ResearchReport;
import com.researchagent.model.Run;
import com.researchagent.model.RunStatus;
import com.researchagent.repository.ReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.show-sql=false")
@Import(RunPersistenceService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReportRevisionPersistenceTest {
    @Autowired RunPersistenceService persistence;
    @Autowired ReportRepository reports;

    @Test
    void savingSecondRevisionLeavesFirstRowAndContentIntact() {
        String runId = UUID.randomUUID().toString();
        persistence.createRun(runId, "alice", "Research", "QUICK", 1000);
        persistence.saveReport(runId, report("# First"));
        ReportEntity first = reports.findTopByRunIdOrderByVersionDesc(runId).orElseThrow();

        persistence.saveReport(runId, report("# Second"));
        List<ReportEntity> history = reports.findByRunIdOrderByVersionDesc(runId);

        assertThat(history).hasSize(2);
        assertThat(history.get(0).getVersion()).isEqualTo(2);
        assertThat(history.get(0).getMarkdownContent()).isEqualTo("# Second");
        assertThat(history.get(1).getId()).isEqualTo(first.getId());
        assertThat(history.get(1).getVersion()).isEqualTo(1);
        assertThat(history.get(1).getMarkdownContent()).isEqualTo("# First");
    }

    @Test
    void legacySingleVersionTwoRowStaysVersionTwo() {
        String runId = UUID.randomUUID().toString();
        persistence.createRun(runId, "alice", "Research", "QUICK", 1000);
        ReportEntity legacy = new ReportEntity();
        legacy.setId(UUID.randomUUID().toString());
        legacy.setRunId(runId);
        legacy.setVersion(2);
        legacy.setQuery("Research");
        legacy.setMarkdownContent("# Previously overwritten report");
        legacy.setCreatedAt(Instant.now());
        reports.saveAndFlush(legacy);

        persistence.saveReport(runId, report("# New revision"));
        List<ReportEntity> history = reports.findByRunIdOrderByVersionDesc(runId);
        assertThat(history).extracting(ReportEntity::getVersion).containsExactly(3, 2);
        assertThat(history.get(1).getMarkdownContent()).isEqualTo("# Previously overwritten report");
    }

    @Test
    void databaseRejectsDuplicateVersionForOneRun() {
        String runId = UUID.randomUUID().toString();
        persistence.createRun(runId, "alice", "Research", "QUICK", 1000);
        persistence.saveReport(runId, report("# First"));
        ReportEntity duplicate = new ReportEntity();
        duplicate.setId(UUID.randomUUID().toString());
        duplicate.setRunId(runId);
        duplicate.setVersion(1);
        duplicate.setQuery("Research");
        duplicate.setMarkdownContent("# Collision");
        duplicate.setCreatedAt(Instant.now());

        assertThatThrownBy(() -> reports.saveAndFlush(duplicate)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void completedRunCommitsDraftAndFinalTogether() {
        String runId = UUID.randomUUID().toString();
        persistence.createRun(runId, "alice", "Research", "QUICK", 1000);
        ResearchReport draft = report("# Draft");
        draft.setRevisionState("DRAFT");
        ResearchReport revised = report("# Final");
        Run completed = Run.builder().id(runId).status(RunStatus.COMPLETED).report(revised).build();
        completed.setReportRevisions(List.of(draft, revised));

        assertThat(persistence.persistRunResult(runId, completed)).isEqualTo(RunStatus.COMPLETED);
        List<ReportEntity> history = reports.findByRunIdOrderByVersionDesc(runId);
        assertThat(history).extracting(ReportEntity::getVersion).containsExactly(2, 1);
        assertThat(history).extracting(ReportEntity::getRevisionState).containsExactly("FINAL", "DRAFT");
        assertThat(history).extracting(ReportEntity::getMarkdownContent).containsExactly("# Final", "# Draft");
    }

    private static ResearchReport report(String markdown) {
        return ResearchReport.builder().query("Research").title("Research brief")
                .markdownContent(markdown).build();
    }
}
