@Nullable
private CompletedMarker ifExpression() {
    final List<NestingScope> scopes = new ArrayList<>();
    final List<Marker> conditionals = new ArrayList<>();
    try {
        if (!this.enterConditional(scopes)) {
            this.discardOverflowedConditional();
            return null;
        }
        while (true) {
            final Marker conditional = this.open();
            conditionals.add(conditional);
            this.expect(MoteKind.IF);
            final int conditionStart = this.parser().position();
            final CompletedMarker condition = this.expression();
            if (condition == null && this.parser().position() != conditionStart
                    && this.currentIs(MoteKind.L_BRACE)) {
                this.discardOverflowedConditional();
                break;
            }
            this.block();
            if (!this.eat(MoteKind.ELSE)) {
                break;
            }
            if (!this.at(MoteKind.IF)) {
                this.block();
                break;
            }
            if (!this.enterConditional(scopes)) {
                this.discardOverflowedConditional();
                break;
            }
        }
        CompletedMarker result = null;
        for (int index = conditionals.size() - 1; index >= 0; index--) {
            result = this.complete(conditionals.get(index), MoteKind.IF_EXPR);
        }
        return result;
    } finally {
        for (int index = scopes.size() - 1; index >= 0; index--) {
            scopes.get(index).close();
        }
    }
}

@NotNull
private CompletedMarker whileExpression() {
    final Marker loop = this.open();
    this.bump();
    this.expression();
    this.block();
    return this.complete(loop, MoteKind.WHILE_EXPR);
}
