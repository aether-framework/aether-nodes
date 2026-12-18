public record ConfFile(@NotNull SyntaxNode syntax) implements AstView {

    @NotNull
    public static final ViewType<ConfFile> TYPE = ViewType.of(FILE, ConfFile::new);

    @SuppressWarnings("RequireJavadocComplete")
    public ConfFile {
        AstView.requireKind(syntax, FILE);
    }
}

public record Entry(@NotNull SyntaxNode syntax) implements Item {

    @NotNull
    public static final ViewType<Entry> TYPE = ViewType.of(ENTRY, Entry::new);

    @SuppressWarnings("RequireJavadocComplete")
    public Entry {
        AstView.requireKind(syntax, ENTRY);
    }

    @Nullable
    public String name() {
        return this.tokenText(IDENT);
    }
}

@NotNull
public static String viewCast() {
    final ConfFile file = ConfFile.TYPE.require(configTree().root());
    final Entry entry = file.child(Entry.TYPE);
    final String result = entry.tokenText(IDENT);
    // "debug"
    return result;
}
