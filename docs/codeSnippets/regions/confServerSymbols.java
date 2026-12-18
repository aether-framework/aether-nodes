@NotNull
@Unmodifiable
private static List<DocumentSymbol> symbols(@NotNull final FeatureContext context) {
    Objects.requireNonNull(context, "context");
    final List<DocumentSymbol> result = new ArrayList<>();
    for (final Section section : sections(context)) {
        context.cancellation().checkCancelled();
        final SyntaxToken name = section.header().name();
        final TextRange headerRange = rangeOf(section.header().syntax());
        if (name == null || headerRange == null) {
            continue;
        }
        int end = headerRange.end();
        final List<DocumentSymbol> children = new ArrayList<>();
        for (final ConfViews.Entry entry : section.entries()) {
            context.cancellation().checkCancelled();
            final TextRange entryRange = rangeOf(entry.syntax());
            if (entryRange == null) {
                continue;
            }
            end = entryRange.end();
            final SyntaxToken key = entry.key();
            if (key == null) {
                continue;
            }
            final SyntaxToken value = entry.value();
            children.add(DocumentSymbol.builder(
                            key.text(), SymbolKind.KEY, entryRange, key.range())
                    .detail(value == null ? null : value.text())
                    .build());
        }
        result.add(DocumentSymbol.builder(
                        name.text(), SymbolKind.NAMESPACE,
                        TextRange.of(headerRange.start(), end), name.range())
                .children(children)
                .build());
    }
    return List.copyOf(result);
}
