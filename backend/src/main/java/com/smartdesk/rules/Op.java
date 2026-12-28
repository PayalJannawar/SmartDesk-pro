package com.smartdesk.rules;

import java.util.Locale;

public enum Op {
    IS("is"), IS_NOT("is_not"), CONTAINS("contains"), NOT_CONTAINS("not_contains"), GREATER_THAN("greater_than"), LESS_THAN("less_than");

    public final String key;

    Op(String key) { this.key = key; }

    public static Op byKey(String key) {
        if (key != null) for (Op o : values()) if (o.key.equals(key.trim().toLowerCase(Locale.ROOT))) return o;
        return null;
    }

    /** Operators that make sense for a kind of field. */
    public static Op[] allowedFor(Field.Kind k) {
        return switch (k) {
            case TEXT -> new Op[]{IS, IS_NOT, CONTAINS, NOT_CONTAINS};
            case SET -> new Op[]{CONTAINS, NOT_CONTAINS};
            case BOOL -> new Op[]{IS};
            case NUMBER, HOURS -> new Op[]{IS, GREATER_THAN, LESS_THAN};
        };
    }
}
