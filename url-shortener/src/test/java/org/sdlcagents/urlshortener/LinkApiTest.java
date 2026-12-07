// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "shortener.rate-limit-per-minute=20")
@AutoConfigureMockMvc
class LinkApiTest {

    /** Time stands still until a test moves it, so neither expiry nor the rate limit depends on speed. */
    @TestConfiguration
    static class FrozenTime {

        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }

    static final class TestClock extends Clock {

        private volatile Instant now = Instant.parse("2030-01-01T00:00:59.999Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }
    }

    @Autowired
    private TestClock clock;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ClickEventRepository clickEvents;

    @Autowired
    private LinkRepository links;

    @Test
    void takenAliasIsAConflictNotAServerError() throws Exception {
        create("{\"url\":\"https://example.com/1\",\"alias\":\"taken\"}").andExpect(status().isCreated());
        create("{\"url\":\"https://example.com/2\",\"alias\":\"taken\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("alias_conflict"));
    }

    @Test
    void ttlIsValidatedAndReturned() throws Exception {
        create("{\"url\":\"https://example.com\",\"ttl_seconds\":3600}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expires_at").isString());
        create("{\"url\":\"https://example.com\",\"ttl_seconds\":59}").andExpect(status().isBadRequest());
        create("{\"url\":\"https://example.com\",\"ttl_seconds\":31536001}").andExpect(status().isBadRequest());
    }

    @Test
    void expiredLinkIsGoneEvenAfterACacheHitAndIsNotCounted() throws Exception {
        create("{\"url\":\"https://example.com\",\"alias\":\"short-lived\",\"ttl_seconds\":60}")
                .andExpect(status().isCreated());
        mvc.perform(get("/short-lived")).andExpect(status().isFound());
        clock.advance(Duration.ofSeconds(60).minusMillis(1));
        mvc.perform(get("/short-lived")).andExpect(status().isFound());
        clock.advance(Duration.ofMillis(1));
        mvc.perform(get("/short-lived")).andExpect(status().isGone());
        mvc.perform(get("/api/v1/links/short-lived/stats")).andExpect(jsonPath("$.total_clicks").value(2));
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/api/v1/links").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void createRedirectStatsAndDelete() throws Exception {
        create("{\"url\":\"https://example.com/page\",\"alias\":\"mine\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.short_url").value("http://localhost:8080/mine"));
        mvc.perform(get("/mine").header("Referer", "https://news.example"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/page"));
        mvc.perform(get("/api/v1/links/mine")).andExpect(jsonPath("$.click_count").value(1));
        mvc.perform(get("/api/v1/links/mine/stats"))
                .andExpect(jsonPath("$.total_clicks").value(1))
                .andExpect(jsonPath("$.unique_visitors").value(1))
                .andExpect(jsonPath("$.top_referrers[0].referrer").value("https://news.example"));
        mvc.perform(delete("/api/v1/links/mine")).andExpect(status().isNoContent());
        mvc.perform(get("/mine")).andExpect(status().isNotFound());
    }

    @Test
    void randomCodeWhenNoAliasIsGiven() throws Exception {
        create("{\"url\":\"https://example.com\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").isString());
    }

    @Test
    void invalidInputIsRejected() throws Exception {
        create("{\"url\":\"ftp://example.com\"}").andExpect(status().isBadRequest());
        create("{\"url\":\"https://example.com\",\"alias\":\"a b\"}").andExpect(status().isBadRequest());
        create("not json").andExpect(status().isBadRequest());
        create("{\"url\":\"https://example.com\",\"alias\":\"healthz\"}").andExpect(status().isConflict());
        mvc.perform(get("/api/v1/links/nothing/stats")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/links/nothing")).andExpect(status().isNotFound());
    }

    @Test
    void onlyAHashOfTheVisitorAddressIsStored() throws Exception {
        create("{\"url\":\"https://example.com\",\"alias\":\"private\"}").andExpect(status().isCreated());
        mvc.perform(get("/private").with(request -> {
            request.setRemoteAddr("203.0.113.7");
            return request;
        })).andExpect(status().isFound());
        String stored = clickEvents.findByCode("private").get(0).getIpHash();
        assertTrue(stored.matches("[0-9a-f]{64}"), stored);
        assertFalse(stored.contains("203.0.113.7"));
    }

    @Test
    void linkCreationIsRateLimitedPerClientAddress() throws Exception {
        for (int i = 0; i < 20; i++) {
            mvc.perform(createFrom("198.51.100.1", "/api/v1/links")).andExpect(status().isBadRequest());
        }
        mvc.perform(createFrom("198.51.100.1", "/api/v1/links"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));
        mvc.perform(createFrom("198.51.100.1", "/api/v1/links;x=1")).andExpect(status().isTooManyRequests());
        mvc.perform(createFrom("198.51.100.2", "/api/v1/links")).andExpect(status().isBadRequest());
    }

    private static MockHttpServletRequestBuilder createFrom(String address, String path) {
        return post(URI.create(path)).contentType(MediaType.APPLICATION_JSON).content("{}").with(request -> {
            request.setRemoteAddr(address);
            return request;
        });
    }

    @Test
    void openApiDocumentIsServed() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/links']").exists());
    }

    @Test
    void healthEndpointsRespond() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
