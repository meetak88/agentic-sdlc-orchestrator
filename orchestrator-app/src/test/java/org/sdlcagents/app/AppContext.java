package org.sdlcagents.app;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** Starts a separate application context, as a new process would, with command-line precedence. */
final class AppContext {

    private AppContext() {
    }

    static ConfigurableApplicationContext start(List<Class<?>> extraConfig, String... properties) {
        List<Class<?>> sources = new ArrayList<>();
        sources.add(OrchestratorApplication.class);
        sources.addAll(extraConfig);
        String[] args = new String[properties.length];
        for (int i = 0; i < properties.length; i++) {
            args[i] = "--" + properties[i];
        }
        return new SpringApplicationBuilder(sources.toArray(new Class<?>[0])).web(WebApplicationType.NONE).run(args);
    }
}
