final ParseResult<Signature> result = Parsing.parse(
        tokens, parser -> new SignatureParser(parser, KINDS),
        SignatureParser::signature);
return result.valueOrThrow();
