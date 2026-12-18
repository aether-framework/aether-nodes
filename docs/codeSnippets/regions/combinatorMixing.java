final Grammar<String> grammar = Grammar.of(VOCABULARY, IDENT);
final ParseResult<String> result = Parsing.parse(tokens("name"), parser -> parser,
        parser -> grammar.parseWith(parser));
return result.valueOrThrow();
