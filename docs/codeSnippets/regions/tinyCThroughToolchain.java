@Blocking
@NotNull
static ToolResult executable(@NotNull final CodeWriter c,
        @NotNull final PresumedNames names,
        @NotNull final SourceMap sources,
        @NotNull final Path output,
        @NotNull final Cancellation cancellation) {
    Objects.requireNonNull(c, "c");
    Objects.requireNonNull(names, "names");
    Objects.requireNonNull(sources, "sources");
    Objects.requireNonNull(output, "output");
    Objects.requireNonNull(cancellation, "cancellation");
    final OutputSourceMap sourceMap = c.sourceMap();
    final CUnit unit = new CUnit(
            GENERATED_FILE_NAME, c.toString(), names, sources, sourceMap::originAt);
    return CBuild.detect().executable(unit, output, cancellation);
}
