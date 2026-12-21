package com.researchagent.cli;

import com.researchagent.agent.ResearchOrchestrator;
import com.researchagent.model.ResearchReport;
import com.researchagent.model.Run;
import com.researchagent.model.RunStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import picocli.CommandLine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ResearchAgentCliRunnerTest {
    @Test
    void printsFullReportWhenLocalCopyWasNotSaved(CapturedOutput output) {
        String markdown = "# Full report\n" + "Evidence paragraph. ".repeat(40);
        ResearchReport report = ResearchReport.builder().markdownContent(markdown).build();
        Run run = Run.builder().id("run-1").status(RunStatus.COMPLETED).report(report).build();
        ResearchOrchestrator orchestrator = mock(ResearchOrchestrator.class);
        when(orchestrator.executeRun(eq("Question"), any(), eq(1500L), any())).thenReturn(run);

        int exitCode = new CommandLine(new ResearchAgentCliRunner(orchestrator))
                .execute("--query", "Question");

        assertThat(exitCode).isZero();
        assertThat(output.getOut()).contains("Local report file could not be saved", markdown)
                .doesNotContain("See ./reports/");
    }
}
