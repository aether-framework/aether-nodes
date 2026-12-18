private static long eval(@NotNull final CalcTrees.Expr expression,
                         @NotNull final ExecutionContext context) {
    context.step();
    return switch (expression) {
        case CalcTrees.Num number -> number.value();
        case CalcTrees.Neg negate -> -eval(negate.operand(), context);
        case CalcTrees.Add add -> eval(add.left(), context) + eval(add.right(), context);
        case CalcTrees.Sub subtract ->
                eval(subtract.left(), context) - eval(subtract.right(), context);
        case CalcTrees.Mul multiply ->
                eval(multiply.left(), context) * eval(multiply.right(), context);
        case CalcTrees.Missing _ -> 0L;
    };
}
