final Syntax<String> qualifiedName = IDENT.then(
        DOT.then(IDENT).many(),
        (head, tail) -> head + String.join("", tail));
final Syntax<List<String>> names = qualifiedName.then(
        COMMA.then(qualifiedName).many(),
        (first, rest) -> {
            final List<String> all = new ArrayList<>();
            all.add(first);
            all.addAll(rest);
            return List.copyOf(all);
        });
final Grammar<List<String>> grammar = Grammar.of(VOCABULARY, names);
return grammar.parse(tokens("a.b,c")).valueOrThrow();
