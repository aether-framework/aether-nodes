record Call(@NotNull SyntaxNode syntax) implements Expr {
    @NotNull
    static final ViewType<Call> TYPE = ViewType.of(of(MoteKind.CALL), Call::new);

    @Nullable
    public Expr callee() {
        return this.nthChild(Expr.TYPE, 0);
    }

    @NotNull
    public @Unmodifiable List<Expr> arguments() {
        final List<Expr> expressions = this.children(Expr.TYPE);
        return expressions.isEmpty()
                ? List.of()
                : List.copyOf(expressions.subList(1, expressions.size()));
    }
}
