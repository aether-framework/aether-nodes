final Syntax<List<String>> names = IDENT.separatedBy(COMMA)
        .between(LP, RP)
        .node(kind(TK.LIST))
        .label("name list");
final ParseResult<List<String>> result = Grammar.of(VOCABULARY, names)
        .parseTree(tokens("(a,b)"), kind(TK.ROOT));
return result.events().dump();
