package org.sdlcagents.app.config;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * Sends traces to Langfuse over OTLP/HTTP. Only under {@code real} and only when both keys are set.
 * Keys are read from the environment and kept in memory.
 */
@Configuration
@Profile("real")
public class LangfuseConfig {

    @Bean
    @ConditionalOnProperty(name = {"LANGFUSE_PUBLIC_KEY", "LANGFUSE_SECRET_KEY"})
    OtlpHttpSpanExporter langfuseSpanExporter(Environment env) {
        String host = env.getProperty("LANGFUSE_HOST", "https://cloud.langfuse.com");
        String credentials = env.getRequiredProperty("LANGFUSE_PUBLIC_KEY") + ":"
                + env.getRequiredProperty("LANGFUSE_SECRET_KEY");
        String basic = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        return OtlpHttpSpanExporter.builder()
                .setEndpoint(host.replaceAll("/+$", "") + "/api/public/otel/v1/traces")
                .addHeader("Authorization", "Basic " + basic)
                .build();
    }
}
