final SourceText text = SourceText.of("<signature>", "List<String> value");
final ParseResult<FieldSyntax> result = Parsing.parse(
        SignatureLexer.tokenize(text),
        ParseOptions.tree().withMaxNesting(128),
        Diagnostics.create(),
        SignatureParser::new,
        SignatureParser::field);
final String events = result.events().dump();
// events starts with FIELD_SIG@0..18
