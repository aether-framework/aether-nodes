@NotNull
private Object binary(@NotNull final MoteSyntax.Binary binary,
                      @NotNull final Environment environment) {
    final MoteSyntax.Expr leftExpression = Objects.requireNonNull(
            binary.left(), "checked left operand");
    final MoteSyntax.Expr rightExpression = Objects.requireNonNull(
            binary.right(), "checked right operand");
    final SyntaxToken operator = Objects.requireNonNull(
            binary.operator(), "checked binary operator");
    final Object left = this.eval(leftExpression, environment);
    if (operator.kind().equals(MoteKind.KINDS.kind(MoteKind.AMP_AMP))) {
        return this.bool(left, leftExpression)
                && this.bool(this.eval(rightExpression, environment), rightExpression);
    }
    if (operator.kind().equals(MoteKind.KINDS.kind(MoteKind.PIPE_PIPE))) {
        return this.bool(left, leftExpression)
                || this.bool(this.eval(rightExpression, environment), rightExpression);
    }
    final Object right = this.eval(rightExpression, environment);
    return this.binaryValues(operator, left, right, leftExpression, rightExpression);
}

@NotNull
private Object binaryValues(@NotNull final SyntaxToken operator,
                            @NotNull final Object left,
                            @NotNull final Object right,
                            @NotNull final MoteSyntax.Expr leftExpression,
                            @NotNull final MoteSyntax.Expr rightExpression) {
    final MoteKind kind = MoteKind.KINDS.require(operator.kind());
    return switch (kind) {
        case PLUS -> this.plus(left, right, leftExpression, rightExpression);
        case MINUS -> this.integer(left, leftExpression) - this.integer(right, rightExpression);
        case STAR -> this.integer(left, leftExpression) * this.integer(right, rightExpression);
        case SLASH -> this.divide(left, right, leftExpression, rightExpression);
        case LT -> this.integer(left, leftExpression) < this.integer(right, rightExpression);
        case LT_EQ -> this.integer(left, leftExpression) <= this.integer(right, rightExpression);
        case GT -> this.integer(left, leftExpression) > this.integer(right, rightExpression);
        case GT_EQ -> this.integer(left, leftExpression) >= this.integer(right, rightExpression);
        case EQ_EQ -> left.equals(right);
        case BANG_EQ -> !left.equals(right);
        default -> throw new IllegalStateException(
                "not an eager binary operator: " + operator.text());
    };
}
