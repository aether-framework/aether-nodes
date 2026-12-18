static final class Grammar extends ParserBase<Kind> {
    Grammar(@NotNull final Parser parser) {
        super(parser, Kind.KINDS);
    }

    @Nullable
    Long sum() {
        final Long result = Pratt.evaluate(this.parser(), OPERATORS, this::number, ARITHMETIC);
        if (result == null) {
            this.parser().errorExpected();
        }
        return result;
    }

    @Nullable
    private Long number(@NotNull final Parser parser) {
        if (!this.at(Kind.NUMBER)) {
            return null;
        }
        if ((this.parser().currentFlags() & TokenFlags.MALFORMED) != 0) {
            this.bump();
            return 0L;
        }
        return this.takeLong(Kind.NUMBER);
    }
}
