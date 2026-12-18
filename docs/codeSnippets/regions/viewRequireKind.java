public record Header(@NotNull SyntaxNode syntax) implements AstView {

    @NotNull
    public static final ViewType<Header> TYPE = ViewType.of(HEADER, Header::new);

    @SuppressWarnings("RequireJavadocComplete")
    public Header {
        AstView.requireKind(syntax, HEADER);
    }

    @Nullable
    public String name() {
        return this.tokenText(IDENT);
    }
}

public static void viewRequireKind() {
    final SyntaxNode section = configTree().root().child(SECTION);
    new Header(section.child(HEADER));
}
