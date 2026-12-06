package org.sdlcagents.agents.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.sdlcagents.core.json.CanonicalJson;

/** Conversion between agent records and the plain maps stored in the workflow context. */
public final class Outputs {

    private Outputs() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> of(Object record) {
        return CanonicalJson.mapper().convertValue(record, Map.class);
    }

    public static <T> T read(Map<String, Object> output, Class<T> type) {
        return CanonicalJson.mapper().convertValue(output, type);
    }

    public static <T> List<T> copy(List<T> list) {
        return list == null ? List.of() : new ArrayList<>(list);
    }
}
