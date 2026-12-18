final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "length lenght"));
final Var length = new Var(Name.of("length"), Ns.VALUE);
final Resolution.NotFound<Var> missing =
        new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
final Diagnostics diagnostics = Diagnostics.create();
final ErrorReported proof = ResolutionDiagnostics.notFound(
        diagnostics, unit.span(7, 13), Ns.VALUE, missing, symbol -> unit.span(0, 6));
final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
return diagnostic.code() + " " + diagnostics.vouchesFor(proof);
