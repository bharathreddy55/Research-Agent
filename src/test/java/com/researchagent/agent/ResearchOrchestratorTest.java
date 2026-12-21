package com.researchagent.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.researchagent.execution.RunLeaseLostException;
import com.researchagent.llm.LlmService;
import com.researchagent.model.AgentType;
import com.researchagent.model.ResearchDepth;
import com.researchagent.model.Run;
import com.researchagent.model.RunStatus;
import com.researchagent.tools.CostTracker;
import com.researchagent.tools.SafeWebReader;
import com.researchagent.tools.SafeWebReader.ExtractedPage;
import com.researchagent.tools.SearchResult;
import com.researchagent.tools.SearchService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResearchOrchestratorTest {

    @TempDir Path directory;

    @Test
    void leaseLossIsNotConvertedIntoAResearchFailure() {
        ResearchOrchestrator orchestrator = new ResearchOrchestrator(
                null, null, null, null, null, null, null, new CostTracker(), directory.toString());

        assertThatThrownBy(() -> orchestrator.executeRun("stale-run", "Question", ResearchDepth.QUICK, 1500,
                (id, status, agent, message, in, out, cost) -> { throw new RunLeaseLostException(id); }))
                .isInstanceOf(RunLeaseLostException.class);
    }

    @Test
    void unavailableLocalFileDoesNotInventASavedPath() throws Exception {
        Path occupiedPath = directory.resolve("not-a-directory");
        Files.writeString(occupiedPath, "occupied");
        CostTracker tracker = new CostTracker();
        LlmService llm = new LlmService("mock", "", "gemini-1.5-flash", "", "", 0.2, tracker);
        ObjectMapper mapper = new ObjectMapper();
        SearchService search = (query, count) -> List.of(SearchResult.builder()
                .url("https://example.org/source").domain("example.org").title("Source").build());
        SafeWebReader web = new SafeWebReader() {
            @Override public ExtractedPage readUrl(String url) {
                return new ExtractedPage(url, "Source", "Saved source text", true, null);
            }
        };
        ResearchOrchestrator orchestrator = new ResearchOrchestrator(
                new PlannerAgent(llm, mapper), new SearcherAgent(search), new ReaderAgent(web, llm, mapper),
                new VerifierAgent(llm, mapper), new WriterAgent(llm),
                new ReflectionCriticAgent(llm, mapper, 1), new CitationValidator(), tracker, occupiedPath.toString());
        List<String> completionMessages = new ArrayList<>();

        Run run = orchestrator.executeRun("file-failure", "Question", ResearchDepth.QUICK, 1500,
                (id, status, agent, message, in, out, cost) -> {
                    if (status == RunStatus.COMPLETED) completionMessages.add(message);
                });

        assertThat(run.getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.getReport()).isNotNull();
        assertThat(run.getLocalReportPath()).isNull();
        assertThat(completionMessages).singleElement().asString().doesNotContain(occupiedPath.toString(), "saved to");
    }

    @Test
    void revisionPassReturnsOriginalDraftAndFinalReport() {
        CostTracker tracker = new CostTracker();
        LlmService llm = new LlmService("openai", "", "", "test-key", "gpt-4o-mini", 0.2, tracker);
        llm.setCustomChatModel(messages -> {
            String stage = ((SystemMessage) messages.get(0)).text();
            String output = stage.contains("PLANNER")
                    ? "{\"subQuestions\":[\"Question\"],\"searchQueries\":[\"Question\"],\"rationale\":\"Test\"}"
                    : stage.contains("READER") ? "{\"claims\":[]}"
                    : stage.contains("VERIFIER") ? "{\"clusters\":[]}"
                    : stage.contains("REFLECTION CRITIC") ? "{\"needsRevision\":true,\"critique\":\"Reorder findings\"}"
                    : "{\"schemaVersion\":\"claim-selections-v1\",\"summaryClaimIds\":[],\"findingClaimIds\":[]}";
            return Response.from(AiMessage.from(output), new TokenUsage(10, 10));
        });
        ObjectMapper mapper = new ObjectMapper();
        SearchService search = (query, max) -> List.of(SearchResult.builder()
                .url("https://example.org/source").domain("example.org").title("Source").build());
        SafeWebReader web = new SafeWebReader() {
            @Override public ExtractedPage readUrl(String url) {
                return new ExtractedPage(url, "Source", "No extractable claims", true, null);
            }
        };
        ResearchOrchestrator orchestrator = new ResearchOrchestrator(
                new PlannerAgent(llm, mapper), new SearcherAgent(search), new ReaderAgent(web, llm, mapper),
                new VerifierAgent(llm, mapper), new WriterAgent(llm),
                new ReflectionCriticAgent(llm, mapper, 1), new CitationValidator(), tracker, directory.toString());

        Run run = orchestrator.executeRun("revision-test", "Question", ResearchDepth.QUICK, 100000, null);

        assertThat(run.getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.getReportRevisions()).hasSize(2);
        assertThat(run.getReportRevisions()).extracting(r -> r.getRevisionState())
                .containsExactly("DRAFT", "FINAL");
        assertThat(run.getReportRevisions()).extracting(r -> r.getVersion()).containsExactly(1, 2);
        assertThat(run.getReportRevisions().get(0).getEvidenceManifestJson()).isNotNull();
        assertThat(run.getReportRevisions().get(1)).isSameAs(run.getReport());
        assertThat(run.getLocalReportPath()).isEqualTo(directory.resolve("report-revision-test.md").toString());
        assertThat(directory.resolve("report-revision-test.md")).exists();
    }

    @Test
    @DisplayName("Should execute complete multi-agent pipeline from query to cited markdown report")
    void shouldExecuteCompleteMultiAgentPipeline() {
        LlmService llmService = new LlmService("mock", "", "gemini-1.5-flash", "", "", 0.2, new CostTracker());
        ObjectMapper objectMapper = new ObjectMapper();
        CostTracker costTracker = new CostTracker();

        SearchService testSearchService = (query, maxResults) -> List.of(
                SearchResult.builder().title("Nature Energy Review").url("https://nature.com/article1").snippet("Solid state battery data").domain("nature.com").score(0.95).build(),
                SearchResult.builder().title("Science Battery Study").url("https://science.org/article2").snippet("Electrolyte stability review").domain("science.org").score(0.92).build()
        );

        SafeWebReader testWebReader = new SafeWebReader() {
            @Override
            public ExtractedPage readUrl(String targetUrl) {
                if (targetUrl.contains("nature.com")) {
                    return new ExtractedPage(targetUrl, "Nature Energy Review", "Solid state electrolytes demonstrated 1000 cycle stability under ambient conditions.", true, null);
                }
                return new ExtractedPage(targetUrl, "Science Battery Study", "Prototypes showed 1000 cycle stability across laboratory trials.", true, null);
            }
        };

        PlannerAgent planner = new PlannerAgent(llmService, objectMapper);
        SearcherAgent searcher = new SearcherAgent(testSearchService);
        ReaderAgent reader = new ReaderAgent(testWebReader, llmService, objectMapper);
        VerifierAgent verifier = new VerifierAgent(llmService, objectMapper);
        WriterAgent writer = new WriterAgent(llmService);
        ReflectionCriticAgent reflectionCritic = new ReflectionCriticAgent(llmService, objectMapper, 1);
        CitationValidator citationValidator = new CitationValidator();

        ResearchOrchestrator orchestrator = new ResearchOrchestrator(
                planner, searcher, reader, verifier, writer, reflectionCritic, citationValidator, costTracker, "./reports"
        );

        Run run = orchestrator.executeRun(
                "What is the commercial state of solid state batteries in 2026?",
                ResearchDepth.QUICK,
                1500,
                (runId, status, agent, message, tIn, tOut, cost) -> {
                    // event callback
                }
        );

        assertThat(run.getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.getReport()).isNotNull();
        assertThat(run.getReport().getMarkdownContent()).isNotBlank();
        assertThat(run.getReport().getMarkdownContent()).contains("DEMO MODE", "SYNTHETIC OUTPUT");
        assertThat(run.getClaims()).isEmpty();
        assertThat(run.getReport().getConfidenceScore()).isEqualTo(0.0);
        assertThat(run.getCostPaise()).isZero();
        assertThat(run.getSteps()).isNotEmpty();
        assertThat(run.getCostPaise()).isGreaterThanOrEqualTo(0);

        // Verify that steps include Planner, Searcher, Reader, Verifier, Writer, Reflection, and Citation Validator
        List<AgentType> executedAgents = run.getSteps().stream().map(s -> s.getAgent()).toList();
        assertThat(executedAgents).contains(
                AgentType.PLANNER,
                AgentType.SEARCHER,
                AgentType.READER,
                AgentType.VERIFIER,
                AgentType.WRITER,
                AgentType.REFLECTION_CRITIC,
                AgentType.CITATION_VALIDATOR
        );
    }
}
