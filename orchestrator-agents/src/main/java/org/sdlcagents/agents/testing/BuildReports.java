package org.sdlcagents.agents.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Parses Surefire XML reports and the JaCoCo CSV report of a Maven project. */
public final class BuildReports {

    private static final Pattern SUITE = Pattern.compile("<testsuite\\s[^>]*>");
    private static final Pattern CASE = Pattern.compile("<testcase\\s([^>]*?)(?:/>|>(.*?)</testcase>)", Pattern.DOTALL);

    private BuildReports() {
    }

    public static BuildResult read(Path projectDir, boolean success, String outputTail) {
        int tests = 0;
        int failures = 0;
        int errors = 0;
        int skipped = 0;
        List<String> failed = new ArrayList<>();
        Path reports = projectDir.resolve("target").resolve("surefire-reports");
        if (Files.isDirectory(reports)) {
            try (Stream<Path> files = Files.list(reports)) {
                for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".xml")).sorted().toList()) {
                    String xml = Files.readString(file, StandardCharsets.UTF_8);
                    Matcher suite = SUITE.matcher(xml);
                    if (suite.find()) {
                        tests += attribute(suite.group(), "tests");
                        failures += attribute(suite.group(), "failures");
                        errors += attribute(suite.group(), "errors");
                        skipped += attribute(suite.group(), "skipped");
                    }
                    Matcher c = CASE.matcher(xml);
                    while (c.find()) {
                        String body = c.group(2);
                        if (body != null && (body.contains("<failure") || body.contains("<error"))) {
                            failed.add(text(c.group(1), "classname") + "." + text(c.group(1), "name"));
                        }
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return new BuildResult(success, tests, failures, errors, skipped, failed, coverage(projectDir), outputTail);
    }

    static Double coverage(Path projectDir) {
        Path csv = projectDir.resolve("target").resolve("site").resolve("jacoco").resolve("jacoco.csv");
        if (!Files.isRegularFile(csv)) {
            return null;
        }
        long missed = 0;
        long covered = 0;
        try {
            List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
            for (int i = 1; i < lines.size(); i++) {
                String[] cells = lines.get(i).split(",");
                missed += Long.parseLong(cells[7]);
                covered += Long.parseLong(cells[8]);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (missed + covered == 0) {
            return null;
        }
        return Math.round(1000.0 * covered / (missed + covered)) / 1000.0;
    }

    private static int attribute(String element, String name) {
        String value = text(element, name);
        return value.isEmpty() ? 0 : Integer.parseInt(value);
    }

    private static String text(String element, String name) {
        Matcher m = Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(element);
        return m.find() ? m.group(1) : "";
    }
}
