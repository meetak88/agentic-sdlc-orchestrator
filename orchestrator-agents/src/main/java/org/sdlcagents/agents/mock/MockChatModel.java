package org.sdlcagents.agents.mock;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Deterministic, offline model: answers with the reviewed file {@code mock/<agent>/<scenario>.json}.
 * Edits may name a {@code contentTemplate} / {@code findTemplate} so that code is reviewable as code.
 * The agent and scenario come from the first marker in the prompt, which agents put at the start of
 * their system message, so requirement text further down cannot redirect it.
 */
public final class MockChatModel implements ChatModel {

    private static final Pattern MARKER = Pattern.compile("\\[agent:([a-z_]+)] \\[scenario:([a-z_]+)]");
    /** The one revised product-owner answer the fixtures know: longer codes. */
    private static final Pattern REVISED = Pattern.compile("(?m)^Answer code_length: 10\\b");

    @Override
    public ChatResponse call(Prompt prompt) {
        Matcher m = MARKER.matcher(prompt.getContents());
        if (!m.find()) {
            throw new IllegalStateException("mock model: prompt has no [agent:..] [scenario:..] marker");
        }
        String resource = resource(m.group(1), m.group(2), prompt);
        try (InputStream in = MockChatModel.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("mock model: no canned answer " + resource);
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(expand(text)))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String resource(String agent, String scenario, Prompt prompt) {
        String base = "/mock/" + agent + "/" + scenario;
        if (REVISED.matcher(prompt.getSystemMessage().getText()).find()
                && MockChatModel.class.getResource(base + "_revised.json") != null) {
            return base + "_revised.json";
        }
        return base + ".json";
    }

    @SuppressWarnings("unchecked")
    private static String expand(String json) {
        Map<String, Object> answer = CanonicalJson.mapper().readValue(json, Map.class);
        if (!(answer.get("edits") instanceof List<?> edits)) {
            return json;
        }
        for (Object o : edits) {
            Map<String, Object> edit = (Map<String, Object>) o;
            if (edit.containsKey("contentTemplate")) {
                edit.put("content", MockTemplates.read((String) edit.remove("contentTemplate")));
            }
            if (edit.containsKey("findTemplate")) {
                edit.put("find", MockTemplates.read((String) edit.remove("findTemplate")));
            }
        }
        return CanonicalJson.write(answer);
    }
}
