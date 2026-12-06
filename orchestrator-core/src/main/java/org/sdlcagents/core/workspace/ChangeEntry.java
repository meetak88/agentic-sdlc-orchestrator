package org.sdlcagents.core.workspace;

/**
 * One file written by a stage. {@code before} is the text the file had before this write
 * (null when the file did not exist), so the write can be undone.
 */
public record ChangeEntry(String stage, String path, String before, String diff, int changedLines) {
}
