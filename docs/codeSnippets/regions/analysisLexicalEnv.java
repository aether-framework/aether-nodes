final LexicalEnv<Var> before = LexicalEnv.empty();
final LexicalEnv<Var> after = before.with(new Var(Name.of("length"), Ns.VALUE));
final Resolution<Var> resolved = after.resolve(Name.of("length"), Ns.VALUE);
return before.depth() + " " + after.depth() + " "
        + (resolved instanceof Resolution.Found<Var>(final Var symbol) ? symbol.name() : "missing");
