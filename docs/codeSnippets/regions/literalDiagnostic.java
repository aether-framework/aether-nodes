final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
final Span span = unit.span(6, 7);
try {
    return LlvmIrLiterals.cString("\uD800", true);
} catch (final IllegalArgumentException exception) {
    final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
            LiteralTarget.LLVM_IR, "a lone surrogate", span);
    return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
}
