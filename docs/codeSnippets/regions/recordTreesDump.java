final Expr expression = new Add(new Num(1), new Neg(new Num(2)));
final String dump = TREES.dump(expression);
return dump;
