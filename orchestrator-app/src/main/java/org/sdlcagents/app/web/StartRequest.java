package org.sdlcagents.app.web;

/**
 * {@code requirement} defaults to {@code scenarios/<scenario>/requirement.txt}. {@code autoApprove}
 * defaults to false: unless the caller asks otherwise, a human decides.
 */
public record StartRequest(String scenario, String requirement, Boolean autoApprove) {

    public StartRequest {
        if (autoApprove == null) {
            autoApprove = false;
        }
    }
}
