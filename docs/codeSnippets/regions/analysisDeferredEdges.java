enum Label {
    PARENT,
    NAMED_IMPORT,
    STAR_IMPORT
}
final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
        PathPattern.label(Label.PARENT).star()
                .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
        LabelOrder.builder(Label.class)
                .declarationsWith()
                .tier(Label.NAMED_IMPORT)
                .tier(Label.STAR_IMPORT)
                .tier(Label.PARENT)
                .build());
final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
final ScopeId root = builder.newScope("root");
final ScopeId util = builder.newScope("util");
final ScopeId main = builder.newScope("main");
builder.declare(root, new Item(Name.of("util"), Ns.MODULE, util));
builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
builder.edge(util, Label.PARENT, root);
builder.edge(main, Label.PARENT, root);
final DeferredEdgeId importUtil = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
        view.resolve(main, Name.of("util"), Ns.MODULE, SyntaxContext.ROOT, lexical)
                instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
final DeferredEdgeId importMissing = builder.deferredEdge(main, Label.STAR_IMPORT, view ->
        view.resolve(main, Name.of("missing"), Ns.MODULE, SyntaxContext.ROOT, lexical)
                instanceof Resolution.Found<Item>(final Item target) ? target.body() : null);
final BuildResult<Item, Label> result = builder.build();
final Resolution<Item> found = result.graph().resolve(main, Name.of("max"), Ns.VALUE, lexical);
return result.iterations() + " " + result.unresolved().equals(List.of(importMissing)) + " "
        + result.target(importUtil) + " "
        + (found instanceof Resolution.Found<Item> ? "found" : "missing");
