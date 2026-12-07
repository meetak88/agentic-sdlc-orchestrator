package org.sdlcagents.agents.fault;

import java.util.List;
import java.util.Map;

import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/** Changes one file in the coding agent's answer, as a model producing a defect would. */
final class PatchingModel implements ChatModel {

    private final ChatModel model;
    private final String path;
    private final String find;
    private final String replacement;

    PatchingModel(ChatModel model, String path, String find, String replacement) {
        this.model = model;
        this.path = path;
        this.find = find;
        this.replacement = replacement;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        ChatResponse response = model.call(prompt);
        if (!prompt.getSystemMessage().getText().startsWith("[agent:implementation]")) {
            return response;
        }
        String json = patch(response.getResult().getOutput().getText());
        return new ChatResponse(List.of(new Generation(new AssistantMessage(json))));
    }

    /** Fails loudly if the target text is gone, so a drill can never pass without its fault. */
    @SuppressWarnings("unchecked")
    private String patch(String json) {
        Map<String, Object> answer = CanonicalJson.mapper().readValue(json, Map.class);
        for (Object o : (List<?>) answer.get("edits")) {
            Map<String, Object> edit = (Map<String, Object>) o;
            String content = (String) edit.get("content");
            if (path.equals(edit.get("path")) && content.contains(find)) {
                edit.put("content", content.replace(find, replacement));
                return CanonicalJson.write(answer);
            }
        }
        throw new IllegalStateException("fault drill cannot be injected: " + path + " has no '" + find.strip() + "'");
    }
}
