@NotNull
public static @Unmodifiable List<ConfViews.Entry> duplicateKeys(@NotNull final SyntaxTree tree) {
    Objects.requireNonNull(tree, "tree");
    final List<ConfViews.Entry> duplicates = new ArrayList<>();
    final Set<String> seen = new HashSet<>();
    String section = null;
    for (final ConfViews.Item item : ConfViews.ConfFile.TYPE.require(tree.root()).items()) {
        switch (item) {
            case ConfViews.Header header -> {
                final SyntaxToken name = header.name();
                section = name == null ? null : name.text();
            }
            case ConfViews.Entry entry -> {
                final SyntaxToken key = entry.key();
                if (section != null && key != null && !seen.add(section + "\n" + key.text())) {
                    duplicates.add(entry);
                }
            }
            case ConfViews.Directive _ -> {
                // Directives do not change the physical section context.
            }
        }
    }
    return List.copyOf(duplicates);
}
