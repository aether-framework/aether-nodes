final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("example.types", "value\n"));
final Diagnostics diagnostics = Diagnostics.create();
final UnifyResult<String> result = new UnifyResult.Mismatch<>(
        "Int", "Bool", "Pair<Int, ?1>", "Pair<Bool, ?1>");
UnifyDiagnostics.report(diagnostics, unit.span(0, 5), result, Function.identity());
final Diagnostic emitted = diagnostics.finish().all().getFirst();
final String answer = emitted.code().id();
