final LayeredConfig config = LayeredConfig.builder()
        .set(Layer.DEFAULT, ConfigPath.of("answer"), IntegerValue.of(42), null)
        .build();
final Diagnostics diagnostics = Diagnostics.create();
final ConfigResolution resolution = config.resolve(
        ResolveOptions.defaults(), diagnostics, cancellation);
final String status = switch (resolution.completion()) {
    case COMPLETE -> Long.toString(resolution.configOrThrow().integer("answer"));
    case CANCELLED -> "cancelled";
    case LIMIT_EXCEEDED -> "limited";
};
final var collected = diagnostics.finish();
// Cancellation.NONE -> 42
// a cancelled token -> cancelled
