@NotNull
static final Strategy<Expr> CONSTANT_FOLD = Strategy.<Expr, Add>rule(Add.class, add -> {
    if (add.left() instanceof Num left && add.right() instanceof Num right) {
        return new Num(left.value() + right.value());
    }
    return null;
}).orElse(Strategy.rule(Sub.class, subtract -> {
    if (subtract.left() instanceof Num left && subtract.right() instanceof Num right) {
        return new Num(left.value() - right.value());
    }
    return null;
})).orElse(Strategy.rule(Mul.class, multiply -> {
    if (multiply.left() instanceof Num left && multiply.right() instanceof Num right) {
        return new Num(left.value() * right.value());
    }
    return null;
}));
