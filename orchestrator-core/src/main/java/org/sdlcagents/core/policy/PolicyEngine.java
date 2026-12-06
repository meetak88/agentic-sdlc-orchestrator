package org.sdlcagents.core.policy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.sdlcagents.core.json.CanonicalJson;

/**
 * Policy guardrails loaded from data ({@code policy/policy.json}), so the security
 * and compliance owners can change rules without touching the orchestrator.
 * Covers content rules (secrets, unsafe code, PII), change control (forbidden,
 * protected and escaping paths, change size) and the dependency allow-list.
 */
public final class PolicyEngine {

    private static final Pattern DEPENDENCY_BLOCK = Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL);
    private static final Pattern GROUP_ID = Pattern.compile("<groupId>\\s*([^<\\s]+)\\s*</groupId>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<\\s]+)\\s*</artifactId>");

    private final List<PolicyRule> rules;
    private final List<String> protectedPaths;
    private final List<String> forbiddenPaths;
    private final int maxChangedLines;
    private final int maxFilesPerRun;
    private final Set<String> dependencyAllowlist;
    private final String version;

    private PolicyEngine(Map<String, Object> data) {
        this.version = stringOr(data, "version", "unversioned");
        this.rules = parseRules(data);
        Map<String, Object> cc = mapOf(data, "change_control");
        this.protectedPaths = stringList(cc, "protected_paths");
        this.forbiddenPaths = stringList(cc, "forbidden_paths");
        this.maxChangedLines = intOr(cc, "max_changed_lines_per_run", 1000);
        this.maxFilesPerRun = intOr(cc, "max_files_per_run", 40);
        this.dependencyAllowlist = new TreeSet<>(stringList(data, "dependency_allowlist"));
    }

    public static PolicyEngine fromJson(String json) {
        @SuppressWarnings("unchecked")
        Map<String, Object> data = CanonicalJson.mapper().readValue(json, Map.class);
        return new PolicyEngine(data);
    }

    public static PolicyEngine load(Path path) {
        try {
            return fromJson(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String version() {
        return version;
    }

    public List<PolicyRule> rules() {
        return rules;
    }

    // ------------------------------------------------------------ content rules

    public List<PolicyFinding> scanText(String path, String text) {
        List<PolicyFinding> findings = new ArrayList<>();
        String[] lines = text.split("\\R", -1);
        for (PolicyRule rule : rules) {
            if (!rule.appliesTo(path)) {
                continue;
            }
            for (int i = 0; i < lines.length; i++) {
                if (rule.pattern().matcher(lines[i]).find()) {
                    findings.add(new PolicyFinding(rule.id(), rule.category(), rule.severity(), path, i + 1,
                            rule.message()));
                }
            }
        }
        return findings;
    }

    /** Re-scans a whole tree (defence in depth after edits were applied). */
    public List<PolicyFinding> scanTree(Path root, Set<String> suffixes) {
        List<PolicyFinding> findings = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return findings;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(p -> Files.isRegularFile(p)).sorted().forEach(p -> files.add(p));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (Path file : files) {
            String rel = root.relativize(file).toString().replace('\\', '/');
            if (rel.startsWith("target/") || rel.contains("/target/") || !hasSuffix(rel, suffixes)) {
                continue;
            }
            try {
                findings.addAll(scanText(rel, Files.readString(file, StandardCharsets.UTF_8)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return findings;
    }

    private static boolean hasSuffix(String path, Set<String> suffixes) {
        for (String s : suffixes) {
            if (path.endsWith(s)) {
                return true;
            }
        }
        return false;
    }

    // ----------------------------------------------------------- change control

    /** Workspace-relative, forward-slash path. Returns at most one finding: escape, forbidden or protected. */
    public List<PolicyFinding> checkPath(String path) {
        String normalized = path.replace('\\', '/');
        boolean absolute = normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*");
        boolean parent = false;
        for (String part : normalized.split("/")) {
            if (part.equals("..")) {
                parent = true;
            }
        }
        if (normalized.isBlank() || absolute || parent) {
            return List.of(new PolicyFinding("CHG-001", "change_control", Severity.BLOCK, path, 0,
                    "path escapes the workspace"));
        }
        for (String g : forbiddenPaths) {
            if (Glob.matches(g, normalized)) {
                return List.of(new PolicyFinding("CHG-002", "change_control", Severity.BLOCK, path, 0,
                        "path is forbidden for agents"));
            }
        }
        for (String g : protectedPaths) {
            if (Glob.matches(g, normalized)) {
                return List.of(new PolicyFinding("CHG-003", "change_control", Severity.APPROVAL, path, 0,
                        "protected path: needs human approval"));
            }
        }
        return List.of();
    }

    /** {@code changedLines}: path -> changed line count for the whole run. */
    public List<PolicyFinding> checkChangeset(Map<String, Integer> changedLines) {
        List<PolicyFinding> findings = new ArrayList<>();
        int total = 0;
        for (Integer n : changedLines.values()) {
            total += n;
        }
        if (total > maxChangedLines) {
            findings.add(new PolicyFinding("CHG-004", "change_control", Severity.BLOCK, "*", 0,
                    "change too large (" + total + " > " + maxChangedLines + " lines): split it"));
        }
        if (changedLines.size() > maxFilesPerRun) {
            findings.add(new PolicyFinding("CHG-005", "change_control", Severity.BLOCK, "*", 0,
                    "too many files changed (" + changedLines.size() + ")"));
        }
        return findings;
    }

    /**
     * Dependencies added to a Maven POM compared with its previous version. A new
     * dependency needs approval unless it is on the allow-list or was already
     * approved for this run (e.g. listed in the plan a human approved).
     */
    public List<PolicyFinding> checkDependencies(String path, String previousPom, String newPom,
                                                 Set<String> approved) {
        Set<String> before = previousPom == null ? Set.of() : dependencies(previousPom);
        List<PolicyFinding> findings = new ArrayList<>();
        for (String dep : dependencies(newPom)) {
            if (before.contains(dep) || dependencyAllowlist.contains(dep) || approved.contains(dep)) {
                continue;
            }
            findings.add(new PolicyFinding("SUP-001", "security", Severity.APPROVAL, path, 0,
                    "dependency '" + dep + "' is not on the allowlist"));
        }
        return findings;
    }

    /** {@code groupId:artifactId} of every {@code <dependency>} in a POM. */
    public static Set<String> dependencies(String pom) {
        Set<String> out = new TreeSet<>();
        Matcher block = DEPENDENCY_BLOCK.matcher(pom);
        while (block.find()) {
            Matcher g = GROUP_ID.matcher(block.group(1));
            Matcher a = ARTIFACT_ID.matcher(block.group(1));
            if (g.find() && a.find()) {
                out.add(g.group(1) + ":" + a.group(1));
            }
        }
        return out;
    }

    public static List<PolicyFinding> blocking(List<PolicyFinding> findings) {
        return withSeverity(findings, Severity.BLOCK);
    }

    public static List<PolicyFinding> needsApproval(List<PolicyFinding> findings) {
        return withSeverity(findings, Severity.APPROVAL);
    }

    private static List<PolicyFinding> withSeverity(List<PolicyFinding> findings, Severity severity) {
        List<PolicyFinding> out = new ArrayList<>();
        for (PolicyFinding f : findings) {
            if (f.severity() == severity) {
                out.add(f);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ parsing

    private static List<PolicyRule> parseRules(Map<String, Object> data) {
        List<PolicyRule> out = new ArrayList<>();
        if (!data.containsKey("rules")) {
            return out;
        }
        for (Object o : (List<?>) data.get("rules")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> r = (Map<String, Object>) o;
            out.add(new PolicyRule(
                    (String) r.get("id"),
                    (String) r.get("category"),
                    Severity.parse((String) r.get("severity")),
                    Pattern.compile((String) r.get("pattern")),
                    (String) r.get("message"),
                    stringList(r, "include"),
                    stringList(r, "exclude")));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOf(Map<String, Object> data, String key) {
        if (data.containsKey(key)) {
            return (Map<String, Object>) data.get(key);
        }
        return Map.of();
    }

    private static List<String> stringList(Map<String, Object> data, String key) {
        List<String> out = new ArrayList<>();
        if (data.containsKey(key)) {
            for (Object o : (List<?>) data.get(key)) {
                out.add(String.valueOf(o));
            }
        }
        return out;
    }

    private static int intOr(Map<String, Object> data, String key, int fallback) {
        if (data.containsKey(key)) {
            return ((Number) data.get(key)).intValue();
        }
        return fallback;
    }

    private static String stringOr(Map<String, Object> data, String key, String fallback) {
        if (data.containsKey(key)) {
            return String.valueOf(data.get(key));
        }
        return fallback;
    }
}
