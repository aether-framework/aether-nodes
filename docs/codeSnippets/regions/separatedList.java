final ParseResult<List<String>> result = Parsing.parse(
        tokens("(x, y, z)"), parser -> new SignatureParser(parser, KINDS),
        SignatureParser::names);
return String.join("/", result.valueOrThrow());
