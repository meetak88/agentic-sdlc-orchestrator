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
 * @param scenariosDir  where each run saves its audit log, metrics and summary, one folder per scenario
 */
@ConfigurationProperties(prefix = "sdlc")
public record SdlcProperties(@DefaultValue(".") String home, @DefaultValue("runs") String runsDir,
                             @DefaultValue("false") boolean buildOffline,
                             @DefaultValue("scenarios") String scenariosDir) {

    public Path homePath() {
        return Path.of(home);
    }

    public Path runsPath() {
        return Path.of(runsDir);
    }

    public Path scenariosPath() {
        return Path.of(scenariosDir);
    }

    public Path policyFile() {
        return homePath().resolve("policy").resolve("policy.json");
    }

    /** The code that brownfield and ambiguous runs start from: the saved greenfield (v1) output. */
    public Path existingProject() {
        return homePath().resolve("scenarios").resolve("greenfield").resolve("workspace");
    }

    public Path demoApprovalsFile() {
        return homePath().resolve("policy").resolve("approvals.demo.json");
    }
}
