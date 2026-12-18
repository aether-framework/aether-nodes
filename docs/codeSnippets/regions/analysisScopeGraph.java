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
builder.declare(root, new Item(Name.of("print"), Ns.VALUE, null));
builder.declare(util, new Item(Name.of("max"), Ns.VALUE, null));
builder.edge(main, Label.PARENT, root);
builder.edge(main, Label.STAR_IMPORT, util);
final ScopeGraph<Item, Label> graph = builder.build().graph();
final Resolution<Item> found = graph.resolve(main, Name.of("max"), Ns.VALUE, lexical);
final List<Candidate<Item, Label>> printed =
        graph.candidates(main, Name.of("print"), Ns.VALUE, SyntaxContext.ROOT, lexical);
return (found instanceof Resolution.Found<Item>(final Item symbol) ? symbol.name().text() : "missing")
        + " " + printed.getFirst().path().getFirst().label();
