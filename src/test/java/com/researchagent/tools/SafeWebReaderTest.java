package com.researchagent.tools;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.researchagent.execution.RunLeaseLostException;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SafeWebReaderTest {

    private final SafeWebReader reader = new SafeWebReader();
    private static WireMockServer wireMockServer;

    @BeforeAll
    static void setUp() {
        wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMockServer.start();
        WireMock.configureFor("localhost", wireMockServer.port());
    }

    @AfterAll
    static void tearDown() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @Test
    @DisplayName("Should block access to IPv4 loopback (127.0.0.1)")
    void shouldBlockLoopbackIpv4() {
        assertThatThrownBy(() -> reader.validateUri(new URI("http://127.0.0.1:8080/test")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("loopback");
    }

    @Test
    @DisplayName("Should block access to localhost hostname")
    void shouldBlockLocalhost() {
        assertThatThrownBy(() -> reader.validateUri(new URI("http://localhost:8080/test")))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Should block access to AWS/Cloud metadata service (169.254.169.254)")
    void shouldBlockCloudMetadata() {
        assertThatThrownBy(() -> reader.validateUri(new URI("http://169.254.169.254/latest/meta-data/")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("cloud metadata");
    }

    @Test
    @DisplayName("Should block access to private RFC 1918 networks (10.0.0.1, 192.168.1.1, 172.20.0.1)")
    void shouldBlockPrivateNetworks() throws Exception {
        assertThatThrownBy(() -> reader.validateIpAddress(InetAddress.getByName("10.0.0.1")))
                .isInstanceOf(SecurityException.class);

        assertThatThrownBy(() -> reader.validateIpAddress(InetAddress.getByName("192.168.1.1")))
                .isInstanceOf(SecurityException.class);

        assertThatThrownBy(() -> reader.validateIpAddress(InetAddress.getByName("172.20.0.1")))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    @DisplayName("Should block access to IPv6 loopback (::1) and Unique Local Address (fc00::/7)")
    void shouldBlockIpv6LoopbackAndUla() throws Exception {
        assertThatThrownBy(() -> reader.validateIpAddress(InetAddress.getByName("::1")))
                .isInstanceOf(SecurityException.class)
                .hasMessageMatching("(?i).*loopback.*");

        assertThatThrownBy(() -> reader.validateIpAddress(InetAddress.getByName("fc00::1")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Unique Local Address");
    }

    @Test
    @DisplayName("Should reject non-HTTP schemes like file:// and ftp://")
    void shouldBlockNonHttpSchemes() {
        assertThatThrownBy(() -> reader.validateUri(new URI("file:///etc/passwd")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Unsupported URI scheme");

        assertThatThrownBy(() -> reader.validateUri(new URI("ftp://internal-server/data")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Unsupported URI scheme");
    }

    @Test
    void shouldBlockUrlCredentials() {
        assertThatThrownBy(() -> reader.validateUri(new URI("https://user:secret@example.com/page")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("user information");
    }

    @Test
    @DisplayName("Should block redirect bypass attempt (A2) pointing to AWS metadata IP 169.254.169.254")
    void shouldBlockRedirectBypassToCloudMetadata() {
        wireMockServer.stubFor(get(urlEqualTo("/safe-public-page"))
                .willReturn(aResponse()
                        .withStatus(302)
                        .withHeader("Location", "http://169.254.169.254/latest/meta-data")));

        // Use custom resolver for the mock server host to pass the first hop check
        SafeWebReader testReader = new SafeWebReader();
        testReader.setDnsResolver(host -> {
            if ("test-public-domain.com".equals(host)) {
                return new InetAddress[]{InetAddress.getByName("93.184.216.34")}; // example.com public IP
            }
            return InetAddress.getAllByName(host);
        });

        SafeWebReader.ExtractedPage page = testReader.readUrl("http://169.254.169.254/latest/meta-data");
        assertThat(page.isSuccess()).isFalse();
        assertThat(page.getErrorMessage()).contains("Blocked by SSRF security guardrail");
    }

    @Test
    void fetchFailureDoesNotExposeExceptionText() {
        reader.setDnsResolver(host -> {
            throw new java.io.IOException("resolver token=private-test-secret");
        });

        SafeWebReader.ExtractedPage page = reader.readUrl("https://example.com/research");

        assertThat(page.isSuccess()).isFalse();
        assertThat(page.getErrorMessage()).isEqualTo("Fetch failed");
    }

    @Test
    void rejectsDnsAnswerChangedToLoopbackAtConnectionTime() {
        AtomicInteger lookups = new AtomicInteger();
        reader.setDnsResolver(host -> lookups.incrementAndGet() == 1
                ? new InetAddress[]{InetAddress.getByName("93.184.216.34")}
                : new InetAddress[]{InetAddress.getByName("127.0.0.1")});

        SafeWebReader.ExtractedPage page = reader.readUrl("http://rebinding.example:" + wireMockServer.port() + "/safe-public-page");

        assertThat(lookups.get()).isGreaterThanOrEqualTo(2);
        assertThat(page.isSuccess()).isFalse();
        assertThat(page.getErrorMessage()).isEqualTo("Blocked by SSRF security guardrail");
    }

    @Test
    void leaseLossDuringResolutionIsNotReducedToFetchFailure() {
        AtomicInteger lookups = new AtomicInteger();
        reader.setDnsResolver(host -> {
            if (lookups.incrementAndGet() == 1) {
                return new InetAddress[]{InetAddress.getByName("93.184.216.34")};
            }
            throw new RunLeaseLostException("run-1");
        });

        assertThatThrownBy(() -> reader.readUrl("https://example.org/source"))
                .isInstanceOf(RunLeaseLostException.class);
        assertThat(lookups.get()).isGreaterThanOrEqualTo(2);
    }
}
