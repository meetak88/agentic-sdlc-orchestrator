package org.sdlcagents.core.policy;

import java.util.regex.Pattern;

/**
 * fnmatch-style glob: {@code *} matches any run of characters including {@code /},
 * {@code ?} one character, {@code [...]} a class ({@code [!...]} negated).
 * Case-sensitive. Same semantics as the policy file was written for.
 */
public final class Glob {

    private Glob() {
    }

    public static boolean matches(String glob, String path) {
        return toPattern(glob).matcher(path).matches();
    }

    public static Pattern toPattern(String glob) {
        StringBuilder re = new StringBuilder();
        int i = 0;
        int n = glob.length();
        while (i < n) {
            char c = glob.charAt(i);
            i++;
            if (c == '*') {
                re.append(".*");
            } else if (c == '?') {
                re.append('.');
            } else if (c == '[') {
                int j = i;
                if (j < n && glob.charAt(j) == '!') {
                    j++;
                }
                if (j < n && glob.charAt(j) == ']') {
                    j++;
                }
                while (j < n && glob.charAt(j) != ']') {
                    j++;
                }
                if (j >= n) {
                    re.append("\\[");
                } else {
                    String body = glob.substring(i, j).replace("\\", "\\\\");
                    i = j + 1;
                    if (body.startsWith("!")) {
                        body = "^" + body.substring(1);
                    } else if (body.startsWith("^")) {
                        body = "\\" + body;
                    }
                    re.append('[').append(body).append(']');
                }
            } else {
                re.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(re.toString(), Pattern.DOTALL);
    }
}
