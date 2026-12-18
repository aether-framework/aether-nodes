final Expr unchanged = TREES.rewriter().bottomUp(expression, Strategy.fail());
final NodeMap<Expr, Expr> origins = NodeMap.create();
final Expr rewritten = TREES.rewriter().withOrigins(origins).bottomUp(expression, fold);
return unchanged == expression && origins.get(rewritten) == expression;
