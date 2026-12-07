package org.sdlcagents.app.config;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.micrometer.observation.ObservationFilter;
import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.graph.SdlcGraph;
import org.sdlcagents.agents.observe.SpanTagFilter;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.agents.testing.MavenBuildRunner;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.policy.PolicyEngine;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SdlcProperties.class)
public class SdlcConfig {

    @Bean
    PolicyEngine policyEngine(SdlcProperties properties) {
        return PolicyEngine.load(properties.policyFile());
    }

    @Bean
    KillSwitch killSwitch() {
        return new KillSwitch();
    }

    @Bean
    BuildRunner buildRunner(SdlcProperties properties) {
        return new MavenBuildRunner(MavenBuildRunner.findWrapper(properties.homePath()), properties.buildOffline(),
                Duration.ofMinutes(10));
    }

    @Bean
    ExecutorService workflowExecutor() {
        return Executors.newFixedThreadPool(2);
    }

    @Bean
    ObservationFilter stageSpanTags() {
        return new SpanTagFilter();
    }

    @Bean
    SdlcGraph sdlcGraph(ChatClient chat, BuildRunner builds, PolicyEngine policy, ObservationRegistry observations) {
        return new SdlcGraph(chat, builds, policy, observations);
    }
}
