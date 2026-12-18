final LexOptions options = LexOptions.defaults()
        .withRange(2, 7)
        .withMaxTokens(32);
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
return List.of(tokens.startOffset(), tokens.endOffset(), options.maxTokens());
