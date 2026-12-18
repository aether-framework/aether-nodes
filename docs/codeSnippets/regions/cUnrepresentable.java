final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
final Span span = unit.span(6, 7);
try {
    return CLiterals.string("\uD800");
} catch (final IllegalArgumentException exception) {
    final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
            LiteralTarget.C, "a lone surrogate", span);
    return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
}
