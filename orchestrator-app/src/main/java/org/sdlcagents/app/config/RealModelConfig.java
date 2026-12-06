package org.sdlcagents.app.config;

import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.llm.ResilientChatModel;
import org.sdlcagents.agents.mock.MockChatModel;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Anthropic behind retry, circuit breaker and fallback to the mock. */
@Configuration
@Profile("real")
public class RealModelConfig {

    @Bean
    ChatClient sdlcChatClient(AnthropicChatModel anthropic, ObservationRegistry observations) {
        return ChatClient.create(ResilientChatModel.withDefaults(anthropic, new MockChatModel()), observations);
    }
}
