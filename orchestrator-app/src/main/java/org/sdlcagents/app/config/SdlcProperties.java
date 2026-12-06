package org.sdlcagents.app.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Directories are bound as strings: a {@code Path} property would be resolved against the servlet
 * context in a web application.
 *
 * @param home          repository root, holding the Maven wrapper and {@code policy/}
 * @param runsDir       where run workspaces and artifacts go
 * @param buildOffline  run the builds of generated code with {@code mvn -o}
 */
@ConfigurationProperties(prefix = "sdlc")
public record SdlcProperties(@DefaultValue(".") String home, @DefaultValue("runs") String runsDir,
                             @DefaultValue("false") boolean buildOffline) {

    public Path homePath() {
        return Path.of(home);
    }

    public Path runsPath() {
        return Path.of(runsDir);
    }

    public Path policyFile() {
        return homePath().resolve("policy").resolve("policy.json");
    }

    public Path demoApprovalsFile() {
        return homePath().resolve("policy").resolve("approvals.demo.json");
    }
}
