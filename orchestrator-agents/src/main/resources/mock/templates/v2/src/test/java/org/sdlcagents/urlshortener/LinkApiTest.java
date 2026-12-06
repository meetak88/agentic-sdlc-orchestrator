// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "shortener.rate-limit-per-minute=1000")
@AutoConfigureMockMvc
class LinkApiTest {

    @Autowired
    private MockMvc mvc;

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
        links.save(new Link("short-lived", "https://example.com", Instant.now(), Instant.now().plusSeconds(1)));
        mvc.perform(get("/short-lived")).andExpect(status().isFound());
        Thread.sleep(1200);
        mvc.perform(get("/short-lived")).andExpect(status().isGone());
        mvc.perform(get("/api/v1/links/short-lived/stats")).andExpect(jsonPath("$.total_clicks").value(1));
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
    void healthEndpointsRespond() throws Exception {
        mvc.perform(get("/healthz")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
