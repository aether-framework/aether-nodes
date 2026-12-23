@NotNull
@Unmodifiable
private static List<CompletionItem> keys(@NotNull final FeatureContext context,
                                         @NotNull final TextRange word) {
    final ConfServer.Section section = ConfServer.sectionAt(context, word.start());
    final SyntaxToken name = section == null ? null : section.header().name();
    final TableSchema table = name == null ? null : ConfCheck.SCHEMA.root().table(name.text());
    if (table == null) {
        return List.of();
    }
    final Set<String> present = new HashSet<>();
    for (final ConfViews.Entry entry : section.entries()) {
        if (entry.key() != null && !entry.key().range().equals(word)) {
            present.add(entry.key().text());
        }
    }
    final String assign = nextIs(context.text(), word.end(), '=') ? "" : " = ";
    final List<CompletionItem> items = new ArrayList<>();
    for (final String key : table.keyNames()) {
        final ValueType type = table.keyType(key);
        if (type != null && !present.contains(key)) {
            items.add(CompletionItem.of(key, CompletionKind.PROPERTY)
                    .withDetail(type.describe()).withInsertText(key + assign));
        }
    }
    return List.copyOf(items);
}
