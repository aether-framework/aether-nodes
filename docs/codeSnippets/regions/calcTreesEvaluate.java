public static long evaluate(@NotNull final Expr root) {
    Objects.requireNonNull(root, "root");
    return TREES.traversal().fold(root, (node, values) -> switch (node) {
        case Num num -> num.value();
        case Neg _ -> -values.get(0);
        case Add _ -> values.get(0) + values.get(1);
        case Sub _ -> values.get(0) - values.get(1);
        case Mul _ -> values.get(0) * values.get(1);
        case Missing _ -> 0L;
    });
}
