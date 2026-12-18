final ParseResult<Long> result = Parsing.parse(
        tokens("9223372036854775808"), parser -> new SignatureParser(parser, KINDS),
        SignatureParser::number);
return result.diagnostics().getFirst().message().toPlainString();
