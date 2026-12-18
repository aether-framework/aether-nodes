@NotNull
public static JsonObject bindings(@NotNull final ResolvedConfig config) {
    Objects.requireNonNull(config, "config");
    final JsonObject.Builder values = JsonObject.builder();
    for (final ResolvedEntry entry : config.entries()) {
        final String name = String.join(".", entry.path().segments());
        switch (entry.value()) {
            case IntegerValue integer -> values.put(name, integer.value());
            case StringValue string -> values.put(name, string.value());
            case BooleanValue bool -> values.put(name, bool.value());
            default -> {
                // Non-scalar configuration values are deliberately absent from the script environment.
            }
        }
    }
    return values.build();
}
