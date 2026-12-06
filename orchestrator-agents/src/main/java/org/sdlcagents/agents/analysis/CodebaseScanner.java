package org.sdlcagents.agents.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.sdlcagents.core.workspace.Workspace;

/** Regex scan of Java sources: packages, controller routes and JPA entities. */
public final class CodebaseScanner {

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+);");
    private static final Pattern CONTROLLER = Pattern.compile("@(?:Rest)?Controller\\b");
    private static final Pattern ENTITY = Pattern.compile("(?m)^@Entity\\b[\\s\\S]*?\\bclass\\s+(\\w+)");
    private static final Pattern CLASS_MAPPING = Pattern.compile(
            "@RequestMapping\\s*\\(\\s*(?:value\\s*=\\s*|path\\s*=\\s*)?\"([^\"]*)\"[^)]*\\)\\s*(?:public\\s+)?class");
    private static final Pattern MAPPING = Pattern.compile(
            "@(Get|Post|Put|Delete|Patch)Mapping(?:\\s*\\(\\s*(?:value\\s*=\\s*|path\\s*=\\s*)?\"([^\"]*)\"[^)]*\\))?");

    private CodebaseScanner() {
    }

    public static CodebaseSummary scan(Workspace workspace) {
        Set<String> packages = new TreeSet<>();
        List<CodebaseSummary.Route> routes = new ArrayList<>();
        Set<String> entities = new TreeSet<>();
        List<String> files = workspace.listFiles();
        for (String file : files) {
            if (!file.endsWith(".java") || file.contains("src/test/")) {
                continue;
            }
            String text = workspace.read(file);
            Matcher p = PACKAGE.matcher(text);
            if (p.find()) {
                packages.add(p.group(1));
            }
            Matcher e = ENTITY.matcher(text);
            if (e.find()) {
                entities.add(e.group(1));
            }
            if (CONTROLLER.matcher(text).find()) {
                String prefix = "";
                Matcher c = CLASS_MAPPING.matcher(text);
                if (c.find()) {
                    prefix = c.group(1);
                }
                Matcher m = MAPPING.matcher(text);
                while (m.find()) {
                    String path = prefix + (m.group(2) == null ? "" : m.group(2));
                    routes.add(new CodebaseSummary.Route(m.group(1).toUpperCase(Locale.ROOT), normalise(path), file));
                }
            }
        }
        return new CodebaseSummary(new ArrayList<>(packages), routes, new ArrayList<>(entities), files);
    }

    /** {@code /{code:[a-z]+}} and {@code /{code}} are the same route. */
    static String normalise(String path) {
        String out = path.replaceAll("\\{(\\w+):(?:[^{}]|\\{[^{}]*})*}", "{$1}");
        return out.isEmpty() ? "/" : out;
    }
}
