void file() {
    this.expression();
}

@Nullable
private CompletedMarker expression() {
    final int start = this.parser().position();
    final CompletedMarker result = Pratt.expression(this.parser(), OPERATORS, this::atom);
    if (result == null) {
        if (this.parser().position() == start) {
            this.parser().errorExpected();
        } else {
            this.discardOverflowedExpressionSuffix();
        }
    }
    return result;
}

@Nullable
private CompletedMarker atom(@NotNull final Parser parser) {
    if (this.at(MoteKind.INT)) {
        final Marker literal = this.open();
        if ((this.parser().currentFlags() & TokenFlags.MALFORMED) == 0) {
            this.takeLong(MoteKind.INT);
        } else {
            this.bump();
        }
        return this.complete(literal, MoteKind.LITERAL);
    }
    if (this.at(MoteKind.STRING) || this.at(MoteKind.TRUE) || this.at(MoteKind.FALSE)) {
        final Marker literal = this.open();
        this.bump();
        return this.complete(literal, MoteKind.LITERAL);
    }
    if (this.at(MoteKind.IDENT)) {
        final Marker name = this.open();
        this.bump();
        return this.complete(name, MoteKind.NAME);
    }
    if (!this.at(MoteKind.L_PAREN)) {
        return null;
    }
    final Marker parenthesized = this.open();
    this.bump();
    this.expression();
    this.expect(MoteKind.R_PAREN);
    return this.complete(parenthesized, MoteKind.PAREN);
}
