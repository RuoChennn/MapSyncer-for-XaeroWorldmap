package com.mapsyncer.util;

import java.util.Properties;

/** Properties 读写辅助：Fabric camelCase 与 Forge snake_case 键名兼容。 */
public final class PropertiesHelper {

    private PropertiesHelper() {}

    /** Escape a single value without rewriting the surrounding comments or key order. */
    public static String escapeValue(String value) {
        String escaped = value.replace("\\", "\\\\").replace("\t", "\\t")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\f", "\\f");
        return escaped.startsWith(" ") ? "\\" + escaped : escaped;
    }

    public static String get(Properties props, String primaryKey, String alternateKey, String defaultValue) {
        String value = props.getProperty(primaryKey);
        if (value == null && alternateKey != null) {
            value = props.getProperty(alternateKey);
        }
        return value != null ? value : defaultValue;
    }
}
