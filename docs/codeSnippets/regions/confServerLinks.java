@NotNull
@Unmodifiable
private static List<DocumentLink> links(@NotNull final FeatureContext context) {
    Objects.requireNonNull(context, "context");
    final TextPreprocessResult expanded = expand(context, context.unit());
    final List<DocumentLink> result = new ArrayList<>();
    for (final IncludeEdge edge : expanded.report().includes()) {
        context.cancellation().checkCancelled();
        if (!edge.kind().equals(IncludeEdgeKind.FAILED)
                && edge.target() != null && edge.directive().unit().equals(context.unit().id())) {
            result.add(new DocumentLink(
                    TextRange.of(edge.directive().start(), edge.directive().end()),
                    VfsPath.of(edge.target()), null, "open " + edge.request()));
        }
    }
    return List.copyOf(result);
}
