package org.sdlcagents.app.web;

/** {@code requirement} defaults to {@code scenarios/<scenario>/requirement.txt}. */
public record StartRequest(String scenario, String requirement, boolean autoApprove) {
}
