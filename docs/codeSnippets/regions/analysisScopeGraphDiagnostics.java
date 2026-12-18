enum Label {
    PARENT,
    NAMED_IMPORT,
    STAR_IMPORT
}
final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("main.mod", "import missing.*"));
final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
final ScopeId main = builder.newScope("main");
final Map<DeferredEdgeId, Span> sites = new HashMap<>();
sites.put(builder.deferredEdge(main, Label.STAR_IMPORT, view -> null), unit.span(7, 14));
final BuildResult<Item, Label> result = builder.build();
final Diagnostics diagnostics = Diagnostics.create();
final List<ErrorReported> proofs = new ArrayList<>();
for (final DeferredEdgeId edge : result.unresolved()) {
    proofs.add(ScopeGraphDiagnostics.unresolved(
            diagnostics, Objects.requireNonNull(sites.get(edge), "site"), "import"));
}
return diagnostics.finish().all().getFirst().code() + " " + proofs.size();
