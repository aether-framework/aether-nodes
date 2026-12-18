@NotNull
public static @Unmodifiable Map<String, Object> bindings(@NotNull final JsonObject json) {
    Objects.requireNonNull(json, "json");
    final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
    for (final Map.Entry<String, JsonValue> member : json.members().entrySet()) {
        final String name = member.getKey();
        final JsonValue value = member.getValue();
        final Object decoded;
        if (value instanceof final JsonNumber number) {
            try {
                decoded = number.longValueExact();
            } catch (final ArithmeticException exception) {
                throw invalidWireMember(name);
            }
        } else if (value instanceof final JsonString string) {
            decoded = string.value();
        } else if (value instanceof final JsonBoolean bool) {
            decoded = bool.value();
        } else {
            throw invalidWireMember(name);
        }
        values.put(name, decoded);
    }
    return Collections.unmodifiableMap(values);
}

@NotNull
public static JsonObject toJson(@NotNull final Map<String, Object> values) {
    Objects.requireNonNull(values, "values");
    final JsonObject.Builder json = JsonObject.builder();
    for (final Map.Entry<String, Object> entry : values.entrySet()) {
        final String name = entry.getKey();
        if (name == null) {
            throw new IllegalArgumentException("JSON member name must not be null");
        }
        switch (entry.getValue()) {
            case Long number -> json.put(name, number.longValue());
            case String string -> json.put(name, string);
            case Boolean bool -> json.put(name, bool.booleanValue());
            case null, default -> throw invalidMapMember(name);
        }
    }
    return json.build();
}
