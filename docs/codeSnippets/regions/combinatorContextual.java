final Syntax<String> property = Combinators.anyOf(
        Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "keyword"),
        Combinators.text(kind(TK.IDENT)).map(name -> "identifier:" + name));
return Grammar.of(VOCABULARY, property).parse(tokens("get")).valueOrThrow();
