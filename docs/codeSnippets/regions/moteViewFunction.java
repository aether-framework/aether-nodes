record Function(@NotNull SyntaxNode syntax) implements Item {
    @NotNull
    static final ViewType<Function> TYPE = ViewType.of(of(MoteKind.FUNCTION), Function::new);

    @Nullable
    public SyntaxToken name() {
        return this.token(of(MoteKind.IDENT));
    }

    @NotNull
    public @Unmodifiable List<Param> params() {
        return this.children(Param.TYPE);
    }

    @Nullable
    public Block body() {
        return this.child(Block.TYPE);
    }
}
