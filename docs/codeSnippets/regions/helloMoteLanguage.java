@NotNull
static final OperatorTable OPERATORS = OperatorTable.builder(Kind.KINDS)
        .infixLeft(1, Kind.BINARY, Kind.PLUS)
        .infixLeft(2, Kind.BINARY, Kind.STAR)
        .operandLabel("number")
        .build();

@NotNull
static final Language HELLO = Language.builder(
                "hello-mote",
                Kind.KINDS,
                RuleLexer.builder(Kind.KINDS)
                        .whitespace(CharClass.PATTERN_WHITE_SPACE, Kind.WHITESPACE)
                        .number(NumberShape.decimalInteger(), Kind.NUMBER)
                        .punctuation()
                        .build())
        .build();

@NotNull
private static final PrattValues<Long> ARITHMETIC = new PrattValues<>() {
    @NotNull
    @Override
    public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                      @Nullable final Long right) {
        final long leftValue = left == null ? 0L : left;
        final long rightValue = right == null ? 0L : right;
        return switch (Kind.KINDS.require(operator)) {
            case PLUS -> leftValue + rightValue;
            case STAR -> leftValue * rightValue;
            default -> throw new IllegalStateException("not an infix operator: " + operator);
        };
    }
};

private HelloMote() {
}
