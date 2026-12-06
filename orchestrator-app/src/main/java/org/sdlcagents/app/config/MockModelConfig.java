package org.sdlcagents.app.config;

import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.mock.MockChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Default: the deterministic mock model. No key, no network. */
@Configuration
@Profile("!real")
public class MockModelConfig {

    @Bean
    ChatClient sdlcChatClient(ObservationRegistry observations) {
        return ChatClient.create(new MockChatModel(), observations);
    }
}
