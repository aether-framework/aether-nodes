final SourceUnit unit = SourceUnit.standalone(SourceText.of("example.expr", "sum + 1"));
final TokenBuffer tokens = TokenBuffer.builder(unit, ExampleKind.KINDS.vocabulary())
        .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
        .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 3, 0)
        .add(ExampleKind.KINDS.kind(ExampleKind.PLUS), 4, 0)
        .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 5, 0)
        .add(ExampleKind.KINDS.kind(ExampleKind.NUMBER), 6, 0)
        .build(7);
return List.of(tokens.size(), tokens.text(0), tokens.flags(0));
