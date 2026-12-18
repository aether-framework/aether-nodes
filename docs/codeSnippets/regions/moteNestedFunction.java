private void function(final boolean nested) {
    try (final NestingScope scope = this.nest()) {
        if (scope.overflowed()) {
            this.discardOverflowedBracedSuffix();
            return;
        }
        final Marker function = this.open();
        final Token keyword = this.take(MoteKind.FN);
        if (nested) {
            this.reportAt(
                    MoteCodes.NESTED_FUNCTION,
                    MoteCodes.NESTED_FUNCTION.message(),
                    keyword);
        }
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
