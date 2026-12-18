public sealed interface Item extends AstView permits Header, Entry, Directive {

    @NotNull
    ViewType<Item> TYPE = ViewType.union(Header.TYPE, Entry.TYPE, Directive.TYPE);
}

public record ConfFile(@NotNull SyntaxNode syntax) implements AstView {

    @NotNull
    public static final ViewType<ConfFile> TYPE = ViewType.of(
            ConfKind.KINDS.kind(ConfKind.FILE), ConfFile::new);

    @SuppressWarnings("RequireJavadocComplete")
    public ConfFile {
        AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.FILE));
    }

    @NotNull
    public @Unmodifiable List<Item> items() {
        return this.children(Item.TYPE);
    }
}

public record Header(@NotNull SyntaxNode syntax) implements Item {

    @NotNull
    public static final ViewType<Header> TYPE = ViewType.of(
            ConfKind.KINDS.kind(ConfKind.HEADER), Header::new);

    @SuppressWarnings("RequireJavadocComplete")
    public Header {
        AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.HEADER));
    }

    @Nullable
    public SyntaxToken name() {
        return this.token(ConfKind.KINDS.kind(ConfKind.KEY));
    }
}

public record Entry(@NotNull SyntaxNode syntax) implements Item {

    @NotNull
    public static final ViewType<Entry> TYPE = ViewType.of(
            ConfKind.KINDS.kind(ConfKind.ENTRY), Entry::new);

    @SuppressWarnings("RequireJavadocComplete")
    public Entry {
        AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.ENTRY));
    }

    @Nullable
    public SyntaxToken key() {
        return this.token(ConfKind.KINDS.kind(ConfKind.KEY));
    }

    @Nullable
    public SyntaxToken assign() {
        return this.token(ConfKind.KINDS.kind(ConfKind.EQ));
    }

    @Nullable
    public SyntaxToken value() {
        return this.token(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT));
    }
}
