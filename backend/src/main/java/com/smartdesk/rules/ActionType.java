package com.smartdesk.rules;

import java.util.Locale;

public enum ActionType {
    SET_PRIORITY, ADD_TAG, REMOVE_TAG, SET_TEAM, SET_HOLD, ESCALATE, CLOSE, NOTIFY_ADMIN;

    public static ActionType byKey(String key) {
        if (key != null) for (ActionType a : values()) if (a.name().equals(key.trim().toUpperCase(Locale.ROOT))) return a;
        return null;
    }
}
