@NotNull
static final QueryDef<Layout, Integer> FIXED_SIZE = QueryDef
        .builder("fixedSize", PacketAnalysis::fixedSize)
        .describe(layout -> "computing the size of " + layout.name().text())
        .build();

@NotNull
static Integer fixedSize(@NotNull final QueryContext context, @NotNull final Layout layout) {
    long total = 0L;
    for (final FieldType field : context.input(FIELDS, layout)) {
        final int size = switch (field) {
            case Builtin builtin -> builtin.bytes();
            case Nested nested -> context.get(FIXED_SIZE, nested.target());
            case Poison _ -> UNKNOWN;
        };
        if (size < 0) {
            return size;
        }
        total += size;
        if (total > Integer.MAX_VALUE) {
            return TOO_LARGE;
        }
    }
    return (int) total;
}
