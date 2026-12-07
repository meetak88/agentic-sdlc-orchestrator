// MOCK TEMPLATE: written by the mock model of the agentic SDLC demo, not by an LLM.
package org.sdlcagents.urlshortener;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/** Spring Boot's simple cache (ConcurrentMapCacheManager); no extra library. */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String LINKS = "links";
}
