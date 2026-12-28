package com.smartdesk.rules;

/** field / op / value as plain strings (they are stored and sent as JSON); see {@link Field} and {@link Op}. */
public record Condition(String field, String op, String value) {}
