package org.sdlcagents.app;

import java.util.Map;

import org.sdlcagents.app.demo.DemoCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class OrchestratorApplication {

    public static void main(String[] args) {
        String[] arguments = DemoCommand.normalise(args);
        boolean demo = DemoCommand.parse(arguments).isPresent();
        SpringApplication application = new SpringApplication(OrchestratorApplication.class);
        if (demo) {
            // a one-shot command: no web server, and keep the log out of the way of the report
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setDefaultProperties(Map.of("logging.level.root", "warn", "spring.main.banner-mode", "off"));
        }
        ConfigurableApplicationContext context = application.run(arguments);
        if (demo) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
