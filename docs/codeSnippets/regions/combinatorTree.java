final ParseResult<List<String>> result = grammar().parseTree(tokens("a,b"), kind(TK.ROOT));
return result.events().dump();
