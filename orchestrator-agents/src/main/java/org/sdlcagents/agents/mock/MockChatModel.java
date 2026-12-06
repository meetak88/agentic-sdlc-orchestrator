package org.sdlcagents.agents.mock;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Deterministic, offline model: answers with the canned file {@code mock/<agent>/<scenario>.json}.
 * The agent and scenario come from the first marker in the prompt, which agents put at the start of
 * their system message, so requirement text further down cannot redirect it.
 */
public final class MockChatModel implements ChatModel {

    private static final Pattern MARKER = Pattern.compile("\\[agent:([a-z_]+)] \\[scenario:([a-z_]+)]");

    @Override
    public ChatResponse call(Prompt prompt) {
        Matcher m = MARKER.matcher(prompt.getContents());
        if (!m.find()) {
            throw new IllegalStateException("mock model: prompt has no [agent:..] [scenario:..] marker");
        }
        String resource = "/mock/" + m.group(1) + "/" + m.group(2) + ".json";
        try (InputStream in = MockChatModel.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("mock model: no canned answer " + resource);
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
