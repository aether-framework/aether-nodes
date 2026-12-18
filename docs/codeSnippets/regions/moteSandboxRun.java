@NotNull
@Blocking
public MoteRunner.Outcome run(@NotNull final String text,
                              @NotNull final Map<String, Object> bindings) {
    Objects.requireNonNull(text, "text");
    Objects.requireNonNull(bindings, "bindings");
    if (this.closed.get()) {
        throw new IllegalStateException("sandbox is closed");
    }
    for (final Map.Entry<String, Object> binding : bindings.entrySet()) {
        Objects.requireNonNull(binding.getKey(), "bindings key");
        final Object value = Objects.requireNonNull(binding.getValue(), "bindings value");
        if (!(value instanceof Long || value instanceof Boolean || value instanceof String)) {
            throw new IllegalArgumentException(
                    "unsupported Mote binding value: " + value.getClass().getName());
        }
    }
    return MoteRunner.run("<script>", text, Map.copyOf(bindings), this.evaluator::run);
}
