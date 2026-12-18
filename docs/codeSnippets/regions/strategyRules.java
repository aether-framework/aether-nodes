final Strategy<Expr> fold = Strategy.<Expr, Add>rule(Add.class, add -> {
    if (add.left() instanceof Num left && add.right() instanceof Num right) {
        return new Num(left.value() + right.value());
    }
    return null;
}).orElse(Strategy.rule(Mul.class, multiply -> {
    if (multiply.left() instanceof Num left && multiply.right() instanceof Num right) {
        return new Num(left.value() * right.value());
    }
    return null;
}));
return fold.apply(new Add(new Num(3), new Num(4)));
