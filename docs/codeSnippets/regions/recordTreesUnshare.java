final Expr shared = new Num(1);
final Expr expression = new Add(shared, shared);
final Expr unshared = TREES.unshare(expression);
return TREES.traversal().firstShared(expression) != null
        && TREES.traversal().firstShared(unshared) == null;
