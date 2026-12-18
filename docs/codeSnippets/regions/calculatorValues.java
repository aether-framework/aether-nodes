@NotNull
@SuppressWarnings("NotJavadoc")
private static final PrattValues<Long> ARITHMETIC = new PrattValues<>() {

    @NotNull
    @Override
    public Long infix(@NotNull final SyntaxKind operator, @Nullable final Long left,
                      @Nullable final Long right) {
        return switch (Kind.KINDS.require(operator)) {
            case PLUS -> value(left) + value(right);
            case MINUS -> value(left) - value(right);
            case STAR -> value(left) * value(right);
            default -> throw new IllegalStateException("not an infix operator: " + operator);
        };
    }

    @NotNull
    @Override
    public Long prefix(@NotNull final SyntaxKind operator, @Nullable final Long operand) {
        return switch (Kind.KINDS.require(operator)) {
            case MINUS -> -value(operand);
            default -> throw new IllegalStateException("not a prefix operator: " + operator);
        };
    }
};
