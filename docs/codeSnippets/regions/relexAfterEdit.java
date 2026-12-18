final ModeTable states = ModeTable.create(LexOptions.defaults().initialModes());
final IncrementalRelexer relexer = IncrementalRelexer.of(LEXER, KINDS.vocabulary(),
        LexOptions.defaults().withStates(states).withLookahead(true));
final TokenBuffer before = relexer.tokenize(SourceUnit.standalone(SourceText.of("demo", "a + b")));
final TextReplacement edit = new TextReplacement(TextRange.of(4, 5), "cd");
final SourceUnit after = SourceUnit.standalone(SourceText.of("demo", edit.applyTo("a + b")));
final RelexResult result = relexer.relex(before, after, TextDelta.of(edit));
return RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(after)) == null;
