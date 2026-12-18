private void function() {
    try (final NestingScope scope = this.nest()) {
        if (scope.overflowed()) {
            this.discardOverflowedBracedSuffix();
            return;
        }
        final Marker function = this.open();
        this.expect(MoteKind.FN);
        this.expect(MoteKind.IDENT);
        this.expect(MoteKind.L_PAREN);
        this.separated(MoteKind.COMMA, MoteKind.R_PAREN, this.set(MoteKind.IDENT), this::parameter);
        this.expect(MoteKind.R_PAREN);
        if (this.eat(MoteKind.COLON)) {
            this.type();
        }
        this.block();
        this.complete(function, MoteKind.FUNCTION);
    }
}

@NotNull
private CompletedMarker parameter() {
    final Marker parameter = this.open();
    this.expect(MoteKind.IDENT);
    this.expect(MoteKind.COLON);
    this.type();
    return this.complete(parameter, MoteKind.PARAM);
}

private void type() {
    final Marker type = this.open();
    this.expect(MoteKind.IDENT);
    this.complete(type, MoteKind.TYPE);
}
