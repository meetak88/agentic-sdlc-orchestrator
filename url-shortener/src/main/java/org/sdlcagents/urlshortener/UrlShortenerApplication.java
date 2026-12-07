// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class UrlShortenerApplication {

    public static void main(String[] args) {
        SpringApplication.run(UrlShortenerApplication.class, args);
    }

    /** The time source of the rate limiter, replaceable in tests. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
