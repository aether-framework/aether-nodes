final Strategy<Expr> eliminateDoubleNegation = Strategy.rule(Neg.class, outer -> {
    if (outer.operand() instanceof Neg inner) {
        return inner.operand();
    }
    return null;
});
final Expr expression = new Neg(new Neg(new Neg(new Neg(new Num(5)))));
return TREES.rewriter()
        .withMaxApplications(100)
        .innermost(expression, eliminateDoubleNegation);
