package org.sdlcagents.core.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Java rules of policy/policy.json (JSEC-*), the src/test exclusion, and the Java protected paths. */
class JavaPolicyRulesTest {

    private static final String MAIN = "src/main/java/org/example/shortener/LinkService.java";
    private static final String TEST = "src/test/java/org/example/shortener/LinkServiceTest.java";

    private final PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));

    private List<String> rules(String path, String line) {
        return policy.scanText(path, line).stream().map(f -> f.rule()).toList();
    }

    private void blocks(String rule, String line) {
        List<PolicyFinding> findings = policy.scanText(MAIN, line);
        assertTrue(findings.stream().anyMatch(f -> f.rule().equals(rule) && f.severity() == Severity.BLOCK),
                rule + " should block: " + line + " (got " + rules(MAIN, line) + ")");
    }

    private void allows(String rule, String line) {
        assertFalse(rules(MAIN, line).contains(rule), rule + " should not match: " + line);
    }

    @Test
    void jsec001BlocksOsCommandExecution() {
        blocks("JSEC-001", "Process p = Runtime.getRuntime().exec(\"rm -rf /\");");
        blocks("JSEC-001", "new ProcessBuilder(\"sh\", \"-c\", cmd).start();");
        blocks("JSEC-001", "import java.lang.ProcessBuilder;");
        allows("JSEC-001", "executor.execute(task);");
        allows("JSEC-001", "statement.executeQuery();");
    }

    @Test
    void jsec002BlocksJvmExit() {
        blocks("JSEC-002", "System.exit(1);");
        blocks("JSEC-002", "Runtime.getRuntime().halt(0);");
        allows("JSEC-002", "SpringApplication.run(App.class, args);");
        allows("JSEC-002", "boolean exitCode = shutdown.exitRequested();");
    }

    @Test
    void jsec003BlocksDisabledTlsVerification() {
        blocks("JSEC-003", "TrustManager[] trustAllCerts = new TrustManager[] { new X509TrustManager() {");
        blocks("JSEC-003", "HttpsURLConnection.setDefaultHostnameVerifier((hostname, session) -> true);");
        blocks("JSEC-003", "HostnameVerifier verifier = (h, s) -> true;");
        blocks("JSEC-003", "builder.setSSLHostnameVerifier(NoopHostnameVerifier.INSTANCE);");
        blocks("JSEC-003", "SslContextBuilder.forClient().trustManager(InsecureTrustManagerFactory.INSTANCE);");
        allows("JSEC-003", "SSLContext ctx = SSLContext.getInstance(\"TLSv1.3\");");
        allows("JSEC-003", "HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();");
    }

    @Test
    void jsec004BlocksHardCodedPasswordsAndTokens() {
        // SEC-001 (from the reference) misses these: punctuation in the value / shorter than 12 characters.
        blocks("JSEC-004", "private static final String DB_PASSWORD = \"S3cr3t!x\";");
        blocks("JSEC-004", "String apiToken = \"ghp_1234abcd\";");
        blocks("JSEC-004", "this.adminCredential = \"letmein99\";");
        allows("JSEC-004", "String password = System.getenv(\"DB_PASSWORD\");");
        allows("JSEC-004", "@Value(\"${app.token}\") String token;");
        allows("JSEC-004", "String token = \"${app.token}\";");
        allows("JSEC-004", "String code = \"abc1234\";");
    }

    @Test
    void secretsInTestSourcesAreAllowed() {
        String fixture = "private static final String API_KEY = \"sk_test_ABCDEF1234567890\";";
        assertTrue(rules(MAIN, fixture).contains("SEC-001"), "still blocked in main sources");
        assertTrue(rules(MAIN, fixture).contains("JSEC-004"));
        assertTrue(rules(TEST, fixture).isEmpty(), "src/test/** is excluded");
        assertTrue(rules("url-shortener/" + TEST, fixture).isEmpty(), "also inside a module directory");
    }

    @Test
    void jsec005BlocksSqlBuiltByConcatenation() {
        blocks("JSEC-005", "String sql = \"SELECT * FROM links WHERE code = '\" + code + \"'\";");
        blocks("JSEC-005", "jdbc.update(\"DELETE FROM links WHERE id = \" + id);");
        blocks("JSEC-005", "stmt.execute(\"INSERT INTO clicks VALUES ('\" + ip + \"')\");");
        blocks("JSEC-005", "String q = base + \" WHERE alias = '\" + alias + \"'\";");
        allows("JSEC-005", "jdbc.query(\"SELECT * FROM links WHERE code = ?\", mapper, code);");
        allows("JSEC-005", "log.info(\"Selected link from cache: \" + code);");
        allows("JSEC-005", "throw new NotFoundException(\"link deleted from store: \" + code);");
    }

    @Test
    void jsec006BlocksCorsOpenToEveryOrigin() {
        blocks("JSEC-006", "@CrossOrigin(\"*\")");
        blocks("JSEC-006", "@CrossOrigin(origins = \"*\")");
        blocks("JSEC-006", "@CrossOrigin(origins = {\"https://app.example.com\", \"*\"})");
        blocks("JSEC-006", "@CrossOrigin");
        blocks("JSEC-006", "registry.addMapping(\"/**\").allowedOrigins(\"*\");");
        blocks("JSEC-006", "registry.addMapping(\"/**\").allowedOriginPatterns(\"*\");");
        allows("JSEC-006", "@CrossOrigin(origins = \"https://app.example.com\")");
        allows("JSEC-006", "registry.addMapping(\"/**\").allowedOrigins(\"https://app.example.com\");");
    }

    @Test
    void javaRulesDoNotApplyToOtherFiles() {
        assertTrue(rules("README.md", "Never call System.exit(1) or new ProcessBuilder(cmd).").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "pom.xml",
            "url-shortener/pom.xml",
            "src/main/resources/application.yml",
            "application.yml",
            "src/main/resources/db/migration/V1__create_links.sql",
            "url-shortener/src/main/resources/db/migration/V2__add_expiry.sql",
            "src/main/java/org/example/shortener/config/SecurityConfig.java",
            "SecurityConfig.java"})
    void javaProtectedPathsNeedApproval(String path) {
        List<PolicyFinding> f = policy.checkPath(path);
        assertEquals(1, f.size(), path);
        assertEquals("CHG-003", f.get(0).rule());
        assertEquals(Severity.APPROVAL, f.get(0).severity());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "src/main/java/org/example/shortener/LinkService.java",
            "src/main/java/org/example/shortener/MySecurityConfig.java",
            "src/main/resources/application-test.yml",
            "docs/migration/notes.md"})
    void lookalikePathsAreNotProtected(String path) {
        assertTrue(policy.checkPath(path).isEmpty(), path);
    }
}
