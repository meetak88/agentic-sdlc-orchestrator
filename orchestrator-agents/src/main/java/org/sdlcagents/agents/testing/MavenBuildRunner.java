package org.sdlcagents.agents.testing;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.context.TransientStageException;

/**
 * Runs the Maven wrapper on the workspace project in a child process. The generated code runs inside
 * that process, so variables that look like credentials are removed from its environment.
 */
public final class MavenBuildRunner implements BuildRunner {

    private final Path wrapper;
    private final boolean offline;
    private final Duration timeout;

    public MavenBuildRunner(Path wrapper, boolean offline, Duration timeout) {
        this.wrapper = wrapper.toAbsolutePath();
        this.offline = offline;
        this.timeout = timeout;
    }

    /** Finds {@code mvnw.cmd} / {@code mvnw} in {@code start} or one of its parents. */
    public static Path findWrapper(Path start) {
        String name = windows() ? "mvnw.cmd" : "mvnw";
        Path dir = start.toAbsolutePath();
        while (dir != null) {
            if (Files.isRegularFile(dir.resolve(name))) {
                return dir.resolve(name);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("no Maven wrapper found above " + start);
    }

    @Override
    public BuildResult run(Path projectDir, String goal) {
        if (!goal.equals("test") && !goal.equals("verify")) {
            throw new IllegalArgumentException("unsupported goal " + goal);
        }
        List<String> command = new ArrayList<>();
        if (windows()) {
            command.addAll(List.of("cmd", "/d", "/c", "call"));
        } else {
            command.add("sh");
        }
        command.addAll(List.of(wrapper.toString(), "-B", "-f", projectDir.toAbsolutePath().resolve("pom.xml").toString()));
        if (offline) {
            command.add("-o");
        }
        command.add(goal);
        deleteReports(projectDir.resolve("target").resolve("surefire-reports"));
        try {
            File log = Files.createTempFile("sdlc-build", ".log").toFile();
            try {
                ProcessBuilder builder = new ProcessBuilder(command)
                        .directory(projectDir.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(log);
                builder.environment().keySet().removeIf(k -> looksSecret(k));
                Process process = builder.start();
                if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                    process.descendants().forEach(p -> p.destroyForcibly());
                    process.destroyForcibly();
                    throw new TransientStageException("build timed out after " + timeout);
                }
                String output = new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
                String tail = output.substring(Math.max(0, output.length() - 3000));
                return BuildReports.read(projectDir, process.exitValue() == 0, tail);
            } finally {
                log.delete();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StageException("build interrupted", e);
        }
    }

    static boolean looksSecret(String variable) {
        String name = variable.toUpperCase(Locale.ROOT);
        return name.contains("KEY") || name.contains("SECRET") || name.contains("TOKEN") || name.contains("PASSWORD")
                || name.startsWith("LANGFUSE") || name.startsWith("ANTHROPIC");
    }

    private static boolean windows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    }

    private static void deleteReports(Path dir) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
