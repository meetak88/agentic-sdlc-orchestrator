package org.sdlcagents.core.workspace;

import java.util.ArrayList;
import java.util.List;

/** Minimal line diff (LCS) producing a unified-style listing and a changed-line count. */
public final class LineDiff {

    private static final long MAX_CELLS = 4_000_000L;

    private LineDiff() {
    }

    public record Result(String text, int changedLines) {
    }

    public static Result diff(String path, String oldText, String newText) {
        List<String> a = lines(oldText);
        List<String> b = lines(newText);
        List<String> out = new ArrayList<>();
        out.add("--- a/" + path);
        out.add("+++ b/" + path);
        int changed = 0;
        if ((long) a.size() * b.size() > MAX_CELLS) {
            for (String l : a) {
                out.add("-" + l);
            }
            for (String l : b) {
                out.add("+" + l);
            }
            return new Result(String.join("\n", out) + "\n", a.size() + b.size());
        }
        int[][] lcs = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                if (a.get(i).equals(b.get(j))) {
                    lcs[i][j] = lcs[i + 1][j + 1] + 1;
                } else {
                    lcs[i][j] = Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
        }
        int i = 0;
        int j = 0;
        while (i < a.size() || j < b.size()) {
            if (i < a.size() && j < b.size() && a.get(i).equals(b.get(j))) {
                i++;
                j++;
            } else if (j < b.size() && (i == a.size() || lcs[i][j + 1] >= lcs[i + 1][j])) {
                out.add("+" + b.get(j));
                j++;
                changed++;
            } else {
                out.add("-" + a.get(i));
                i++;
                changed++;
            }
        }
        return new Result(String.join("\n", out) + "\n", changed);
    }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String l : text.split("\\R", -1)) {
            out.add(l);
        }
        if (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return out;
    }
}
