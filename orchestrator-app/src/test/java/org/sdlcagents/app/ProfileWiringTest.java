package org.sdlcagents.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.ConfigurableApplicationContext;

/** Wiring of both profiles. The only HTTP call goes to a stand-in on the loopback interface. */
class ProfileWiringTest {

    @TempDir
    Path dir;

    @Test
    void defaultProfileHasNoProviderAndNoExporter() {
        try (ConfigurableApplicationContext app = AppContext.start(List.of(),
                "spring.datasource.url=jdbc:h2:mem:mockprofile", "sdlc.home=..", "sdlc.runs-dir=" + dir, "sdlc.scenarios-dir=" + dir)) {
            assertEquals(0, app.getBeanNamesForType(AnthropicChatModel.class).length);
            assertEquals(0, app.getBeanNamesForType(OtlpHttpSpanExporter.class).length);
            assertEquals(1, app.getBeanNamesForType(ChatClient.class).length);
        }
    }

    @Test
    void realProfileWiresAnthropicAndLangfuse() {
        try (ConfigurableApplicationContext app = AppContext.start(List.of(),
                "spring.profiles.active=real", "spring.datasource.url=jdbc:h2:mem:realprofile", "sdlc.home=..",
                "sdlc.runs-dir=" + dir, "sdlc.scenarios-dir=" + dir, "ANTHROPIC_API_KEY=dummy-for-wiring-test",
                "LANGFUSE_PUBLIC_KEY=dummy-public", "LANGFUSE_SECRET_KEY=dummy-secret",
                "LANGFUSE_HOST=http://127.0.0.1:9")) {
            assertEquals(1, app.getBeanNamesForType(AnthropicChatModel.class).length);
            assertEquals(1, app.getBeanNamesForType(OtlpHttpSpanExporter.class).length);
            assertEquals(1, app.getBeanNamesForType(ChatClient.class).length);
        }
    }

    @Test
    void realProfileSendsTheConfiguredRequestToTheProvider() throws IOException {
        try (FakeAnthropic provider = new FakeAnthropic();
             ConfigurableApplicationContext app = AppContext.start(List.of(),
                     "spring.profiles.active=real", "spring.datasource.url=jdbc:h2:mem:realrequest", "sdlc.home=..",
                     "sdlc.runs-dir=" + dir, "sdlc.scenarios-dir=" + dir, "ANTHROPIC_API_KEY=dummy-for-wiring-test",
                     "SDLC_MODEL=claude-opus-5-5", "spring.ai.anthropic.base-url=" + provider.url(),
                     "management.tracing.export.enabled=false")) {

            String answer = app.getBean(ChatClient.class).prompt().user("hello").call().content();

            assertEquals("from the fake provider", answer);
            assertEquals(1, provider.requests.size());
            String request = provider.requests.get(0);
            assertTrue(request.startsWith("/v1/messages "), request);
            assertTrue(request.contains("\"model\":\"claude-opus-5-5\""), request);
            assertTrue(request.contains("\"max_tokens\":16000"), request);
            assertFalse(request.contains("temperature"), request);
        }
    }
}
