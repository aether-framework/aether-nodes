private static final RecordTrees<Expr> TREES = RecordTrees.of(Expr.class, MethodHandles.lookup());

public static long recordTreesSetup() {
    final Expr expression = new Add(new Num(3), new Mul(new Num(2), new Num(2)));
    return TREES.traversal().fold(expression, (node, children) -> {
        if (node instanceof Num number) {
            return number.value();
        }
        if (node instanceof Add) {
            return children.get(0) + children.get(1);
        }
        if (node instanceof Mul) {
            return children.get(0) * children.get(1);
        }
        return -children.getFirst();
    });
}
