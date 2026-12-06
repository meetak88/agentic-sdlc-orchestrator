package org.sdlcagents.agents.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildReportsTest {

    @TempDir
    Path dir;

    @Test
    void parsesSurefireAndJacocoReports() throws IOException {
        Path reports = Files.createDirectories(dir.resolve("target/surefire-reports"));
        Files.writeString(reports.resolve("TEST-a.xml"), """
                <testsuite name="a" tests="3" errors="0" skipped="1" failures="1">
                  <testcase name="ok" classname="a.A" time="0.1"/>
                  <testcase name="bad" classname="a.A" time="0.1"><failure message="no">trace</failure></testcase>
                </testsuite>
                """);
        Path jacoco = Files.createDirectories(dir.resolve("target/site/jacoco"));
        Files.writeString(jacoco.resolve("jacoco.csv"), """
                GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED
                g,p,A,0,0,0,0,1,3
                """);

        BuildResult result = BuildReports.read(dir, false, "tail");

        assertEquals(3, result.tests());
        assertEquals(1, result.failures());
        assertEquals(1, result.skipped());
        assertEquals(List.of("a.A.bad"), result.failedTests());
        assertEquals(0.75, result.lineCoverage());
    }

    @Test
    void credentialsAreNotPassedToTheBuildOfGeneratedCode() {
        assertTrue(MavenBuildRunner.looksSecret("ANTHROPIC_API_KEY"));
        assertTrue(MavenBuildRunner.looksSecret("LANGFUSE_HOST"));
        assertTrue(MavenBuildRunner.looksSecret("github_token"));
        assertFalse(MavenBuildRunner.looksSecret("JAVA_HOME"));
        assertFalse(MavenBuildRunner.looksSecret("PATH"));
    }
}
