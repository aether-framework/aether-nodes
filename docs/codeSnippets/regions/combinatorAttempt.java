final Syntax<String> call = IDENT.followedBy(LP).followedBy(RP).map(name -> "call:" + name);
final Syntax<String> member = IDENT.followedBy(DOT).then(IDENT,
        (ignored, name) -> "member:" + name);
final Grammar<String> grammar = Grammar.of(VOCABULARY, Combinators.attemptAnyOf(call, member));
return grammar.parse(tokens("value.name")).valueOrThrow();
