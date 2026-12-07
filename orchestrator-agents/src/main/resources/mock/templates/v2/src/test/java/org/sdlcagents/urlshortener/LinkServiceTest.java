// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;

import org.junit.jupiter.api.Test;

class LinkServiceTest {

    @Test
    void codesAreSevenBase62Characters() {
        CodeGenerator generator = new CodeGenerator();
        for (int i = 0; i < 100; i++) {
            assertTrue(generator.next().matches("[0-9A-Za-z]{7}"));
        }
    }

    @Test
    void onlyHttpAndHttpsUrlsWithAHostAreValid() {
        UrlValidator validator = new UrlValidator();
        assertTrue(validator.isValid("https://example.com/a?b=c"));
        assertTrue(validator.isValid("http://example.com"));
        assertFalse(validator.isValid("ftp://example.com"));
        assertFalse(validator.isValid("javascript:alert(1)"));
        assertFalse(validator.isValid("https://user@example.com"));
        assertFalse(validator.isValid("not a url"));
        assertFalse(validator.isValid(""));
    }

    @Test
    void linksWithoutExpiryStayValid() {
        Link link = new Link("code", "https://example.com", java.time.Instant.now());
        assertEquals(null, link.getExpiresAt());
    }

    @Test
    void rateLimitIsPerClientAndPerMinute() {
        // every timestamp is passed in, so the clock is never read
        RateLimitFilter filter = new RateLimitFilter(2, Clock.systemUTC());
        assertTrue(filter.allow("a", 0));
        assertTrue(filter.allow("a", 1));
        assertFalse(filter.allow("a", 2));
        assertTrue(filter.allow("b", 2));
        assertFalse(filter.allow("a", 59_999));
        assertTrue(filter.allow("a", 60_000));
        assertEquals(7, CodeGenerator.LENGTH);
    }
}
