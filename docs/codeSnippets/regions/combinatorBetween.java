final Grammar<List<String>> grammar = Grammar.of(VOCABULARY,
        IDENT.separatedBy(COMMA).between(LP, RP));
final ParseResult<List<String>> result = grammar.parse(tokens("(a, b)"));
final List<String> value = result.value();
return value == null ? List.of() : value;
