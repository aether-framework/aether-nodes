@NotNull
public static LineAst parseAst(@NotNull final String text) {
    Objects.requireNonNull(text, "text");
    final SourceMap sources = SourceMap.create();
    final SourceUnit unit = sources.addRoot(SourceText.of("<ast>", text));
    final Diagnostics diagnostics = LANGUAGE.newDiagnostics();
    final LineAst ast = LANGUAGE.parse(
            unit, diagnostics, Cancellation.NONE,
            tokens -> SyntaxSink.building(tokens, new LineAst.Factory(tokens)));
    diagnostics.finish();
    return ast;
}
