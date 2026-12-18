final Grammar<String> grammar = Grammar.of(VOCABULARY,
        IDENT.then(DOT.then(IDENT).many(),
                (head, tail) -> head + String.join("", tail)));
return grammar.describe();
