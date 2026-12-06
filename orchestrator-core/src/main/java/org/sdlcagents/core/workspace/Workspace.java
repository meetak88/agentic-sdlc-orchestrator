package org.sdlcagents.core.workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.sdlcagents.core.context.StageException;

/**
 * The directory the agents' product code lives in. Pure edit computation,
 * reads, writes, and snapshot / restore for rollback. Build output and local
 * databases are not part of snapshots.
 */
public final class Workspace {

    private final Path root;

    public Workspace(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /** Pure function: current text (null = file absent) + edit -> new text. */
    public static String compute(String current, Edit edit) {
        if (edit.op() == EditOp.CREATE) {
            if (current != null) {
                throw new EditConflictException(edit.path() + " already exists");
            }
            return edit.content();
        }
        if (current == null) {
            throw new EditConflictException(edit.path() + " does not exist");
        }
        if (edit.op() == EditOp.APPEND) {
            return stripTrailingNewlines(current) + "\n" + edit.content();
        }
        int count = occurrences(current, edit.find());
        if (count != 1) {
            throw new EditConflictException(edit.path() + ": anchor text found " + count + " times (need exactly 1)");
        }
        int at = current.indexOf(edit.find());
        return current.substring(0, at) + edit.content() + current.substring(at + edit.find().length());
    }

    /** Resolves a workspace-relative path, refusing anything that escapes the root. */
    public Path resolve(String relative) {
        Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root)) {
            throw new StageException("path escapes the workspace: " + relative);
        }
        return p;
    }

    /** File text, or null when the file does not exist. */
    public String read(String relative) {
        Path p = resolve(relative);
        if (!Files.isRegularFile(p)) {
            return null;
        }
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Raw write. Only {@link GuardedWriter} calls this, after policy validation. */
    void write(String relative, String text) {
        Path p = resolve(relative);
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void delete(String relative) {
        try {
            Files.deleteIfExists(resolve(relative));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Workspace-relative paths of all files, excluding build output and local databases. */
    public List<String> listFiles() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return out;
        }
        // target/ is not descended into: a Maven build may be changing it while another stage lists files
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root) && dir.getFileName().toString().equals("target")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    String rel = root.relativize(file).toString().replace('\\', '/');
                    if (!ignored(rel)) {
                        out.add(rel);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    public void snapshot(Path dest) {
        deleteTree(dest);
        try {
            Files.createDirectories(dest);
            for (String rel : listFiles()) {
                Path target = dest.resolve(rel);
                Files.createDirectories(target.getParent());
                Files.copy(root.resolve(rel), target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Replaces the workspace contents with {@code snapshot}. */
    public void restore(Path snapshot) {
        deleteTree(root);
        try {
            Files.createDirectories(root);
            if (!Files.isDirectory(snapshot)) {
                return;
            }
            List<Path> files = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(snapshot)) {
                walk.filter(p -> Files.isRegularFile(p)).forEach(p -> files.add(p));
            }
            for (Path f : files) {
                Path target = root.resolve(snapshot.relativize(f).toString());
                Files.createDirectories(target.getParent());
                Files.copy(f, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean ignored(String rel) {
        return rel.startsWith("target/") || rel.contains("/target/")
                || rel.endsWith(".mv.db") || rel.endsWith(".trace.db");
    }

    static void deleteTree(Path dir) {
        if (!Files.exists(dir)) {
            return;
        }
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                    Files.delete(d);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int occurrences(String text, String find) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(find, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + find.length();
        }
    }

    private static String stripTrailingNewlines(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '\n') {
            end--;
        }
        return s.substring(0, end);
    }
}
