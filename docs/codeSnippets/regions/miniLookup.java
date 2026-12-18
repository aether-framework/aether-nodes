final int context = table.contextOf(reference.span());
final Resolution<Decl> local = graph.resolve(
        reference.scope(), reference.name(), Ns.LOCAL, context,
        LEXICAL, null, cancellation);
if (local instanceof final Resolution.Found<Decl> found) {
    bindings.add(new Binding(reference.span(), reference.name(), found.symbol()));
    continue;
}
if (local instanceof final Resolution.Ambiguous<Decl> ambiguous) {
    ResolutionDiagnostics.ambiguous(diagnostics, reference.span(), ambiguous, Decl::span);
    bindings.add(new Binding(reference.span(), reference.name(), null));
    continue;
}
if (!(local instanceof Resolution.NotFound<Decl> localNotFound)) {
    bindings.add(new Binding(reference.span(), reference.name(), null));
    continue;
}
