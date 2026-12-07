// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;

import org.junit.jupiter.api.Test;

class LinkServiceTest {

    @Test
    void codesAreTenBase62Characters() {
        CodeGenerator generator = new CodeGenerator();
        for (int i = 0; i < 100; i++) {
            assertTrue(generator.next().matches("[0-9A-Za-z]{10}"));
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
    void rateLimitIsPerClientAndPerMinute() {
        // every timestamp is passed in, so the clock is never read
        RateLimitFilter filter = new RateLimitFilter(2, Clock.systemUTC());
        assertTrue(filter.allow("a", 0));
        assertTrue(filter.allow("a", 1));
        assertFalse(filter.allow("a", 2));
        assertTrue(filter.allow("b", 2));
        assertFalse(filter.allow("a", 59_999));
        assertTrue(filter.allow("a", 60_000));
        assertEquals(10, CodeGenerator.LENGTH);
    }

    @Test
    void privateLoopbackAndLinkLocalTargetsAreRejected() {
        UrlValidator validator = new UrlValidator();
        String[] internal = {"http://localhost/a", "http://app.localhost", "http://LOCALHOST./", "http://127.0.0.1:8080",
            "http://10.1.2.3", "http://172.16.0.1", "http://192.168.1.1", "http://169.254.169.254/latest",
            "http://0.0.0.0", "http://[::1]/", "http://[fe80::1]", "http://[fd00::1]", "http://[::ffff:127.0.0.1]"};
        for (String url : internal) {
            assertFalse(validator.isValid(url), url);
        }
        assertTrue(validator.isValid("http://172.32.0.1"));
        assertTrue(validator.isValid("http://[2001:db8::1]"));
    }
}
