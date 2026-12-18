@NotNull
public @Unmodifiable Map<String, Object> execute(@NotNull final ExecutionContext context) {
    Objects.requireNonNull(context, "context");
    final de.splatgames.aether.nodes.runtime.Environment globals =
            de.splatgames.aether.nodes.runtime.Environment.root();
    final Frame root = new Frame(this.rootLayout, null);
    root.set(this.globalsSlot, globals);
    for (final Map.Entry<String, Object> binding : this.bindings.entrySet()) {
        globals.define(binding.getKey(), binding.getValue());
    }
    for (final Map.Entry<String, Function> function : this.functions.entrySet()) {
        globals.define(function.getKey(), function.getValue());
    }
    for (final Map.Entry<String, ObjectCode> definition : this.lazyBodies.entrySet()) {
        final String name = definition.getKey();
        final ObjectCode code = definition.getValue();
        final Span span = Objects.requireNonNull(this.definitionSpans.get(name));
        globals.define(name, Thunk.of(name, span, nested -> code.execute(root, nested)));
    }
    final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
    for (final String name : this.names) {
        final Span span = Objects.requireNonNull(this.definitionSpans.get(name));
        context.statement(span);
        final Object value = globals.lookup(name);
        if (!(value instanceof final Thunk<?> thunk)) {
            throw new IllegalStateException("validated lazy definition is not a thunk: " + name);
        }
        values.put(name, thunk.force(context));
    }
    return Collections.unmodifiableMap(values);
}
