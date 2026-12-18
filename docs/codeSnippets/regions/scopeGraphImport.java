enum Label {
    IMPORT
}
final ResolutionPolicy<Label> imports = ResolutionPolicy.of(
        Label.class,
        PathPattern.label(Label.IMPORT),
        LabelOrder.builder(Label.class).declarationsWith().tier(Label.IMPORT).build());
final ScopeGraph.Builder<Item, Label> builder = ScopeGraph.builder(Label.class);
final ScopeId library = builder.newScope("library");
final ScopeId application = builder.newScope("application");
builder.declare(library, new Item(Name.of("parseConfig"), Ns.VALUE, null));
builder.edge(application, Label.IMPORT, library);
final ScopeGraph<Item, Label> graph = builder.build().graph();
final Resolution<Item> result = graph.resolve(
        application, Name.of("parseConfig"), Ns.VALUE, imports);
return result instanceof Resolution.Found<Item>(final Item found)
        ? found.name().text() : "missing";
