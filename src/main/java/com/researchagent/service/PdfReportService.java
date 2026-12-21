package com.researchagent.service;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.researchagent.dto.ReportResponse;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * Styled PDF export of saved research evidence.
 *
 * <p>Converts saved research Markdown reports into styled XHTML and renders
 * PDF documents with cover headers, an evidence-status label, executive summary
 * callout boxes, and formatted citations bibliographies using Flexmark and OpenHTMLtoPDF.</p>
 */
@Service
public class PdfReportService {

    private static final Logger log = LoggerFactory.getLogger(PdfReportService.class);
    static final int MAX_MARKDOWN_CHARS = 500_000;
    static final int MAX_TITLE_CHARS = 2_000;
    private static final int MAX_CACHED_PDF_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CACHE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_CACHE_ENTRIES = 8;
    private static final Semaphore RENDER_SLOTS = new Semaphore(2);

    private final Parser flexmarkParser;
    private final HtmlRenderer flexmarkRenderer;
    private final String outputDir;
    private final Map<CacheKey, byte[]> pdfCache = new LinkedHashMap<>(16, 0.75f, true);
    private int cachedBytes;

    private record CacheKey(String reportId, String runId, int version, String title,
                            Instant createdAt, String evidencePolicy, int totalSources,
                            String markdownDigest) {}

    public PdfReportService(@Value("${research-agent.reports.output-dir:./reports}") String outputDir) {
        this.outputDir = outputDir;
        MutableDataSet options = new MutableDataSet();
        this.flexmarkParser = Parser.builder(options).build();
        this.flexmarkRenderer = HtmlRenderer.builder(options).build();
    }

    /**
     * Renders a {@link ReportResponse} to a PDF byte array.
     */
    public byte[] generatePdfBytes(ReportResponse report) {
        String markdown = report.getMarkdownContent();
        if ((markdown != null && markdown.length() > MAX_MARKDOWN_CHARS)
                || (report.getTitle() != null && report.getTitle().length() > MAX_TITLE_CHARS)) {
            throw new ResponseStatusException(HttpStatus.valueOf(413), "Report is too large for PDF export");
        }
        CacheKey cacheKey = new CacheKey(report.getId(), report.getRunId(), report.getVersion(),
                report.getTitle(), report.getCreatedAt(), report.getEvidencePolicy(),
                report.getTotalSources(), sha256(markdown == null ? "" : markdown));
        synchronized (pdfCache) {
            byte[] cached = pdfCache.get(cacheKey);
            if (cached != null) return cached.clone();
        }
        if (!RENDER_SLOTS.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PDF renderer is busy; try again shortly");
        }
        try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            String xhtml = buildStyledXhtml(report);
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            // In OpenHTMLtoPDF 1.0.10, image loading bypasses the access predicates.
            // Reject URI resolution too, so no resource reaches any stream loader.
            // Absolute citation links are written directly as PDF annotations.
            builder.useUriResolver((baseUri, uri) -> null);
            // Deny every resource protocol, both before and after URI resolution.
            builder.useExternalResourceAccessControl((uri, type) -> false,
                    ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            builder.useExternalResourceAccessControl((uri, type) -> false,
                    ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            builder.withHtmlContent(xhtml, null);
            builder.toStream(os);
            builder.run();
            byte[] rendered = os.toByteArray();
            if (rendered.length <= MAX_CACHED_PDF_BYTES) {
                synchronized (pdfCache) {
                    byte[] previous = pdfCache.put(cacheKey, rendered);
                    if (previous != null) cachedBytes -= previous.length;
                    cachedBytes += rendered.length;
                    while (pdfCache.size() > MAX_CACHE_ENTRIES || cachedBytes > MAX_CACHE_BYTES) {
                        CacheKey eldest = pdfCache.keySet().iterator().next();
                        cachedBytes -= pdfCache.remove(eldest).length;
                    }
                }
                return rendered.clone();
            }
            return rendered;
        } catch (Exception e) {
            log.error("Failed to render PDF for run {} (error type: {})", report.getRunId(), e.getClass().getSimpleName());
            throw new RuntimeException("PDF generation failed", e);
        } finally {
            RENDER_SLOTS.release();
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Generates and writes the PDF file to disk, returning the saved path.
     */
    public Path generateAndSavePdf(ReportResponse report) {
        byte[] pdfBytes = generatePdfBytes(report);
        try {
            Path dir = Paths.get(outputDir);
            if (!Files.exists(dir)) {
                Files.createDirectories(dir);
            }
            Path pdfPath = dir.resolve("report-" + report.getRunId() + ".pdf");
            Files.write(pdfPath, pdfBytes);
            log.info("Saved PDF report to {}", pdfPath);
            return pdfPath;
        } catch (IOException e) {
            log.error("Failed to write PDF report to disk for run {} (error type: {})", report.getRunId(), e.getClass().getSimpleName());
            throw new RuntimeException("Could not save PDF report", e);
        }
    }

    /**
     * Builds clean, standards-compliant XHTML from Markdown report content.
     */
    String buildStyledXhtml(ReportResponse report) {
        String rawMarkdown = report.getMarkdownContent() != null ? report.getMarkdownContent() : "";
        com.vladsch.flexmark.util.ast.Node document = flexmarkParser.parse(rawMarkdown);
        String bodyHtml = flexmarkRenderer.render(document);

        // Report content is untrusted. Only retain text formatting and citation links.
        Document jsoupDoc = Jsoup.parseBodyFragment(bodyHtml);
        jsoupDoc.select("script,style,link,iframe,object,embed,svg,math,img,video,audio,source").remove();
        Safelist formatting = new Safelist()
                .addTags("p", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
                        "ul", "ol", "li", "blockquote", "pre", "code", "strong", "em",
                        "b", "i", "s", "del", "table", "thead", "tbody", "tfoot", "tr", "th", "td", "a")
                .addAttributes("a", "href", "title")
                .addProtocols("a", "href", "http", "https", "#")
                .preserveRelativeLinks(true);
        jsoupDoc = new Cleaner(formatting).clean(jsoupDoc);
        jsoupDoc.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml);
        String cleanBodyXml = jsoupDoc.body().html();

        String dateStr = report.getCreatedAt() != null
                ? DateTimeFormatter.ofPattern("MMMM d, yyyy").withZone(ZoneId.systemDefault()).format(report.getCreatedAt())
                : "Recent";

        String evidenceLabel = "QUOTATION_ORIGIN_ONLY".equals(report.getEvidenceAssessment())
                ? "Quotation origin checked; claim support and source independence unassessed"
                : "Legacy report; evidence checks unavailable";

        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                <head>
                    <meta http-equiv="Content-Type" content="text/html; charset=UTF-8"/>
                    <title>%s</title>
                    <style type="text/css">
                        @page {
                            size: A4;
                            margin: 20mm 15mm 20mm 15mm;
                            @bottom-right {
                                content: "Page " counter(page) " of " counter(pages);
                                font-family: 'Helvetica Neue', Helvetica, Arial, sans-serif;
                                font-size: 8pt;
                                color: #888888;
                            }
                            @bottom-left {
                                content: "ResearchAgent • Autonomous Multi-Agent Research System";
                                font-family: 'Helvetica Neue', Helvetica, Arial, sans-serif;
                                font-size: 8pt;
                                color: #888888;
                            }
                        }
                        body {
                            font-family: 'Helvetica Neue', Helvetica, Arial, sans-serif;
                            font-size: 10pt;
                            line-height: 1.6;
                            color: #1f2937;
                        }
                        .header-container {
                            border-bottom: 2px solid #2563eb;
                            padding-bottom: 12px;
                            margin-bottom: 20px;
                        }
                        .brand-tag {
                            font-size: 8pt;
                            font-weight: bold;
                            color: #2563eb;
                            text-transform: uppercase;
                            letter-spacing: 1px;
                            margin-bottom: 4px;
                        }
                        h1.report-title {
                            font-size: 18pt;
                            font-weight: 700;
                            color: #111827;
                            margin: 4px 0 8px 0;
                            line-height: 1.25;
                        }
                        .meta-bar {
                            font-size: 8.5pt;
                            color: #4b5563;
                            margin-top: 6px;
                        }
                        .badge {
                            display: inline-block;
                            padding: 2px 8px;
                            border-radius: 4px;
                            font-weight: bold;
                            font-size: 8pt;
                        }
                        .badge-evidence { background-color: #e0f2fe; color: #075985; border: 1px solid #7dd3fc; }
                        h2 {
                            font-size: 13pt;
                            color: #1e3a8a;
                            border-bottom: 1px solid #e5e7eb;
                            padding-bottom: 4px;
                            margin-top: 18px;
                            margin-bottom: 8px;
                        }
                        h3 {
                            font-size: 11pt;
                            color: #1f2937;
                            margin-top: 12px;
                            margin-bottom: 6px;
                        }
                        p { margin: 0 0 10px 0; }
                        ul, ol { margin: 0 0 10px 0; padding-left: 20px; }
                        li { margin-bottom: 4px; }
                        blockquote {
                            background-color: #f8fafc;
                            border-left: 3px solid #3b82f6;
                            margin: 12px 0;
                            padding: 8px 14px;
                            font-style: italic;
                            color: #334155;
                        }
                        table {
                            width: 100%%;
                            border-collapse: collapse;
                            margin: 14px 0;
                            font-size: 8.5pt;
                        }
                        th {
                            background-color: #f1f5f9;
                            color: #1e293b;
                            font-weight: 600;
                            text-align: left;
                            padding: 6px 8px;
                            border: 1px solid #cbd5e1;
                        }
                        td {
                            padding: 6px 8px;
                            border: 1px solid #cbd5e1;
                            vertical-align: top;
                        }
                        tr:nth-child(even) { background-color: #f8fafc; }
                        code {
                            font-family: 'Courier New', Courier, monospace;
                            background-color: #f1f5f9;
                            padding: 1px 4px;
                            border-radius: 3px;
                            font-size: 9pt;
                        }
                    </style>
                </head>
                <body>
                    <div class="header-container">
                        <div class="brand-tag">RESEARCHAGENT • INTELLIGENCE BRIEF</div>
                        <h1 class="report-title">%s</h1>
                        <div class="meta-bar">
                            <strong>Date:</strong> %s &#160;|&#160;
                            <strong>Sources Found:</strong> %d &#160;|&#160;
                            <strong>Evidence:</strong> <span class="badge badge-evidence">%s</span>
                        </div>
                    </div>

                    <div class="content-body">
                        %s
                    </div>
                </body>
                </html>
                """.formatted(
                escapeXml(report.getTitle() != null ? report.getTitle() : "Research Brief"),
                escapeXml(report.getTitle() != null ? report.getTitle() : "Research Brief"),
                escapeXml(dateStr),
                report.getTotalSources(),
                escapeXml(evidenceLabel),
                cleanBodyXml
        );
    }

    private static String escapeXml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
