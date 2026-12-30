@NotNull
@Unmodifiable
private static List<NavigationTarget> definition(@NotNull final FeatureContext context, final int offset) {
    Objects.requireNonNull(context, "context");
    final SourceUnit root = context.unit();
    final TextPreprocessResult expanded = expand(context, context.unit());
    final Set<SourceId> currentSources = currentDefinitionSources(expanded, root, context.cancellation());
    final List<FileRange> fallback = new ArrayList<>(1);
    for (final ExpansionFrame frame : ExpansionNavigator.of(root.map())
            .expansionsAt(root.span(offset, offset))) {
        context.cancellation().checkCancelled();
        if (frame.definitionSite() == null || !currentSources.contains(frame.definitionSite().unit())) {
            continue;
        }
        final FileRange located = context.locate(frame.definitionSite());
        if (located == null) {
            continue;
        }
        if (frame.callSite().start() == offset) {
            return List.of(NavigationTarget.of(located.file(), located.range()));
        }
        if (fallback.isEmpty()) {
            fallback.add(located);
        }
    }
    return fallback.isEmpty() ? List.of()
            : List.of(NavigationTarget.of(fallback.getFirst().file(), fallback.getFirst().range()));
}
