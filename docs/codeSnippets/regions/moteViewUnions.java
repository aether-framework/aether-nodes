sealed interface Item extends AstView permits Function, Let, ExprStmt, Expr {
    @NotNull
    ViewType<Item> TYPE = ViewType.union(Function.TYPE, Let.TYPE, ExprStmt.TYPE, Expr.TYPE);
}

sealed interface Expr extends Item
        permits Literal, Name, Paren, Prefix, Binary, Assign, Call, Block, If, While {
    @NotNull
    ViewType<Expr> TYPE = ViewType.union(
            Literal.TYPE, Name.TYPE, Paren.TYPE, Prefix.TYPE, Binary.TYPE,
            Assign.TYPE, Call.TYPE, Block.TYPE, If.TYPE, While.TYPE);
}
