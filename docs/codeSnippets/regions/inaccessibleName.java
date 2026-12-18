final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "secret"));
final Var secret = new Var(Name.of("secret"), Ns.VALUE);
final Visibility<Var> visibility = symbol -> "private to its module";
final Resolution.Inaccessible<Var> inaccessible =
        new Resolution.Inaccessible<>(secret, visibility.denial(secret));
final Diagnostics diagnostics = Diagnostics.create();
final ErrorReported _ = ResolutionDiagnostics.inaccessible(
        diagnostics, unit.span(), inaccessible);
return diagnostics.finish().all().getFirst().code().id();
