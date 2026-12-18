final StringBuilder trace = new StringBuilder();
final ParseOptions options = ParseOptions.tree()
        .withTracer(ParseTracer.printing(trace, false));
final ParseResult<Void> result = Parsing.parseTree(
        tokens("x"), kind(SnippetKind.ROOT), options, Diagnostics.create(),
        parser -> parser, parser -> parser.expect(kind(SnippetKind.IDENT)));
if (result.events() == null) {
    throw new IllegalStateException("tree parse did not produce events");
}
return trace.toString();
