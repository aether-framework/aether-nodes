@NotNull
static SyntaxTree parseAndCheck(@NotNull final SourceUnit unit,
                                @NotNull final Diagnostics diagnostics) {
    Objects.requireNonNull(unit, "unit");
    Objects.requireNonNull(diagnostics, "diagnostics");
    final SyntaxTree tree = Mote.LANGUAGE.parse(unit, diagnostics, Cancellation.NONE);
    check(tree, diagnostics);
    return tree;
}

@NotNull
public static String report(@NotNull final String name, @NotNull final String text) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(text, "text");
    final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
    final SourceUnit unit = sources.addRoot(SourceText.of(name, text));
    final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
    parseAndCheck(unit, diagnostics);
    final DiagnosticList result = diagnostics.finish();
    return Mote.LANGUAGE.render(result, sources);
}
