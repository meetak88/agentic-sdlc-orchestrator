package org.sdlcagents.agents.support;

import java.util.Map;
import java.util.TreeMap;

import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.workspace.Workspace;

/** Content hash of every file of a workspace (build output excluded). */
public final class WorkspaceHash {

    private WorkspaceHash() {
    }

    public static String of(Workspace workspace) {
        Map<String, String> hashes = new TreeMap<>();
        for (String file : workspace.listFiles()) {
            hashes.put(file, CanonicalJson.sha256(workspace.read(file)));
        }
        return CanonicalJson.fingerprint(hashes);
    }
}
