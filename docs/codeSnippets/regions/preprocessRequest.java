final SourceUnit root = SourceMap.create().addRoot(
        SourceText.of("main.conf", ""),
        ResourceId.parse("mem:/main.conf"));
final Diagnostics diagnostics = Diagnostics.create();
final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/main.conf", ""));
final Budget budget = Budget.defaults();
final PreprocessRequest request = PreprocessRequest
        .of(root, diagnostics)
        .withResolver(resolver)
        .withBudget(budget);
return (request.sources() == root.map())
        + " " + (request.cancellation() == Cancellation.NONE);
