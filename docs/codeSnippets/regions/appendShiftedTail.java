final TokenBuffer previous = sampleBuffer();
final SourceUnit edited = SourceUnit.standalone(SourceText.of("slice.expr", "ab+b"));
final TokenBuffer tokens = TokenBuffer.builder(edited, ExampleKind.KINDS.vocabulary())
        .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
        .appendShifted(previous, 1, previous.size(), 1)
        .build(4);
return List.of(tokens.size(), tokens.text(0), tokens.text(2));
