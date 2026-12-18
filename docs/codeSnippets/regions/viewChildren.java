public record Section(@NotNull SyntaxNode syntax) implements Item {

    @NotNull
    public static final ViewType<Section> TYPE = ViewType.of(SECTION, Section::new);

    @SuppressWarnings("RequireJavadocComplete")
    public Section {
        AstView.requireKind(syntax, SECTION);
    }

    @Nullable
    public Header header() {
        return this.child(Header.TYPE);
    }

    @NotNull
    public @Unmodifiable List<Entry> entries() {
        return this.children(Entry.TYPE);
    }
}

@NotNull
public static @Unmodifiable List<String> viewChildren() {
    final ConfFile file = new ConfFile(configTree().root());
    final List<String> result = file.children(Item.TYPE).stream()
            .map(view -> view.kind().name())
            .toList();
    // ["SECTION", "ENTRY"]
    return result;
}
