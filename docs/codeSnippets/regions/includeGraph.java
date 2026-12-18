final Map<String, String> files = Map.of(
        "/main.conf", "include common.conf\ninclude local.conf\n",
        "/common.conf", "",
        "/local.conf", "include common.conf\n");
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
        SourceText.of("main.conf", files.get("/main.conf")),
        ResourceId.parse("mem:/main.conf"));
final IncludeGraph<Integer> graph = IncludeGraph
        .builder(resolver, loader)
        .resolve(root, Diagnostics.create());
return graph.nodes().stream().map(IncludeNode::resource).toList()
        + " " + graph.edges().stream().map(IncludeEdge::kind).toList();
