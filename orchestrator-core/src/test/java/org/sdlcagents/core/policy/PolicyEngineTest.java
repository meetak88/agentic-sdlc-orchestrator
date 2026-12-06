package org.sdlcagents.core.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Governance 6: policy rules loaded from policy/policy.json. */
class PolicyEngineTest {

    private final PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));

    private static List<String> rules(List<PolicyFinding> findings) {
        return findings.stream().map(f -> f.rule()).toList();
    }

    @Test
    void hardCodedSecretIsBlocked() {
        List<PolicyFinding> f = policy.scanText("src/main/resources/application.properties",
                "spring.datasource.url=jdbc:h2:mem:x\napi_key = \"sk_live_ABCDEF1234567890\"\n");
        assertEquals(List.of("SEC-001"), rules(f));
        assertEquals(Severity.BLOCK, f.get(0).severity());
        assertEquals(2, f.get(0).line());
    }

    @Test
    void privateKeyMaterialIsBlocked() {
        assertEquals(List.of("SEC-002"), rules(policy.scanText("key.txt", "-----BEGIN RSA PRIVATE KEY-----")));
    }

    @Test
    void pathsOutsideTheWorkspaceAreBlocked() {
        assertEquals(List.of("CHG-001"), rules(policy.checkPath("../outside.java")));
        assertEquals(List.of("CHG-001"), rules(policy.checkPath("/etc/passwd")));
        assertEquals(List.of("CHG-001"), rules(policy.checkPath("C:\\Windows\\win.ini")));
        assertEquals(List.of("CHG-001"), rules(policy.checkPath("src/../../x")));
    }

    @Test
    void forbiddenPathsAreBlocked() {
        assertEquals(List.of("CHG-002"), rules(policy.checkPath(".github/workflows/ci.yml")));
        assertEquals(List.of("CHG-002"), rules(policy.checkPath("policy/policy.json")));
        assertEquals(List.of("CHG-002"), rules(policy.checkPath(".env")));
        assertEquals(List.of("CHG-002"), rules(policy.checkPath("certs/server.key")));
    }

    @Test
    void protectedPathsNeedApproval() {
        List<PolicyFinding> f = policy.checkPath("shortener/storage.py");
        assertEquals(List.of("CHG-003"), rules(f));
        assertEquals(Severity.APPROVAL, f.get(0).severity());
        assertTrue(policy.checkPath("src/main/java/App.java").isEmpty());
    }

    @Test
    void newDependencyNeedsApprovalUnlessAlreadyPresentOrApproved() {
        String before = pom("org.springframework.boot:spring-boot-starter-web");
        String after = pom("org.springframework.boot:spring-boot-starter-web", "com.example:left-pad");

        List<PolicyFinding> f = policy.checkDependencies("pom.xml", before, after, Set.of());
        assertEquals(List.of("SUP-001"), rules(f));
        assertEquals(Severity.APPROVAL, f.get(0).severity());
        assertTrue(f.get(0).message().contains("com.example:left-pad"));

        assertTrue(policy.checkDependencies("pom.xml", before, after, Set.of("com.example:left-pad")).isEmpty());
        assertTrue(policy.checkDependencies("pom.xml", after, after, Set.of()).isEmpty());
        assertEquals(2, policy.checkDependencies("pom.xml", null, after, Set.of()).size(), "greenfield: all are new");
    }

    @Test
    void oversizedChangeIsBlocked() {
        assertEquals(List.of("CHG-004"), rules(policy.checkChangeset(Map.of("A.java", 3001))));
        assertTrue(policy.checkChangeset(Map.of("A.java", 10)).isEmpty());
    }

    @Test
    void globsFollowFnmatchSemantics() {
        assertTrue(Glob.matches(".github/*", ".github/workflows/ci.yml"), "* crosses directories");
        assertTrue(Glob.matches("*.pem", "deep/dir/cert.pem"));
        assertTrue(Glob.matches("file?.txt", "file1.txt"));
        assertTrue(Glob.matches("[!a]*", "b.txt"));
        assertTrue(!Glob.matches("tests/*", "src/tests/x"));
    }

    static String pom(String... deps) {
        StringBuilder sb = new StringBuilder("<project><dependencies>");
        for (String d : deps) {
            String[] ga = d.split(":");
            sb.append("<dependency><groupId>").append(ga[0]).append("</groupId><artifactId>").append(ga[1])
                    .append("</artifactId></dependency>");
        }
        return sb.append("</dependencies></project>").toString();
    }
}
