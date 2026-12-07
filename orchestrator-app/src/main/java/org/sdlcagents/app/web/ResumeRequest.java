package org.sdlcagents.app.web;

import java.util.Map;

/** Answers to open assumptions, keyed by assumption key. */
public record ResumeRequest(Map<String, String> answers) {
}
