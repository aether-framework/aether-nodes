static final class CalcParser extends ParserBase<Kind> {

    CalcParser(@NotNull final Parser parser) {
        super(parser, Kind.KINDS);
    }

    @Nullable
    Long expression() {
        final Long result = Pratt.evaluate(this.parser(), OPERATORS, this::atom, ARITHMETIC);
        if (result == null) {
            this.parser().errorExpected();
        }
        return result;
    }

    @Nullable
    private Long atom(@NotNull final Parser parser) {
        if (this.at(Kind.NUMBER)) {
            return this.takeLong(Kind.NUMBER);
        }
        if (!this.eat(Kind.L_PAREN)) {
            return null;
        }
        final Long inner = Pratt.evaluate(parser, OPERATORS, this::atom, ARITHMETIC);
        if (inner == null) {
            this.parser().errorExpected();
        }
        this.expect(Kind.R_PAREN);
        return inner == null ? 0L : inner;
    }
}
