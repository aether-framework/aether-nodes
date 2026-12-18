record Binary(@NotNull SyntaxNode syntax) implements Expr {
    @NotNull
    static final ViewType<Binary> TYPE = ViewType.of(of(MoteKind.BINARY), Binary::new);

    @Nullable
    public Expr left() {
        return this.nthChild(Expr.TYPE, 0);
    }

    @Nullable
    public SyntaxToken operator() {
        return this.token(MoteParser.OPERATORS.operatorTokens());
    }

    @Nullable
    public Expr right() {
        return this.nthChild(Expr.TYPE, 1);
    }
}
