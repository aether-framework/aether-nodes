final Map<String, String> files = Map.of(
        "/a.conf", "include b.conf\n",
        "/b.conf", "include a.conf\n");
final ResourceResolver resolver = ResourceResolvers.inMemory(files);
final IncludeLoader<Integer> loader = (unit, diagnostics, cancellation) -> {
    final String text = unit.text().asString();
    final List<IncludeRequest> requests = new ArrayList<>();
    int lineStart = 0;
    while (lineStart < text.length()) {
        cancellation.checkCancelled();
        int lineEnd = text.indexOf('\n', lineStart);
        if (lineEnd < 0) {
            lineEnd = text.length();
        }
        if (text.startsWith("include ", lineStart)) {
            final int requestStart = lineStart + 8;
            requests.add(new IncludeRequest(
                    unit.span(requestStart, lineEnd),
                    text.substring(requestStart, lineEnd)));
        }
        lineStart = lineEnd + 1;
    }
    return new IncludeParse<>(requests.size(), requests);
};
final SourceUnit root = SourceMap.create().addRoot(
        SourceText.of("a.conf", files.get("/a.conf")),
        ResourceId.parse("mem:/a.conf"));
final Diagnostics diagnostics = Diagnostics.create();
final IncludeGraph<Integer> graph = IncludeGraph
        .builder(resolver, loader)
        .resolve(root, diagnostics);
final IncludeNode<Integer> b = Objects.requireNonNull(
        graph.node(ResourceId.parse("mem:/b.conf")));
final IncludeRequest cycle = new IncludeRequest(b.unit().span(8, 14), "a.conf");
final Diagnostic diagnostic = diagnostics.finish().get(0);
return diagnostic.message().toPlainString()
        + " | " + diagnostic.notes().get(0).message().toPlainString()
        + " | " + graph.failure(cycle);
