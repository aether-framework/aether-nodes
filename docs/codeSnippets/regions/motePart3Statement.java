private void statement() {
    if (this.at(MoteKind.LET) || this.at(MoteKind.VAR)) {
        this.binding();
        return;
    }
    final Marker statement = this.open();
    final int expressionStart = this.parser().position();
    final CompletedMarker expression = this.statementExpression();
    if (expression == null) {
        statement.abandon();
        if (this.parser().position() == expressionStart) {
            this.bumpError("expected a statement");
        }
        return;
    }
    if (this.eat(MoteKind.SEMI)) {
        this.complete(statement, MoteKind.EXPR_STMT);
        return;
    }
    if (this.currentIs(MoteKind.R_BRACE) || this.atEof()
            || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.IF_EXPR))
            || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.WHILE_EXPR))
            || expression.kind().equals(MoteKind.KINDS.kind(MoteKind.BLOCK))) {
        statement.abandon();
        return;
    }
    this.expect(MoteKind.SEMI);
    this.complete(statement, MoteKind.EXPR_STMT);
}
