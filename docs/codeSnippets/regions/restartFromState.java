final ModeStack base = ModeStack.of(new Interpolation(0));
final ModeTable states = ModeTable.create(base);
final LexOptions options = LexOptions.defaults()
        .withInitialModes(base)
        .withStates(states)
        .withLookahead(true);
final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
final int state = tokens.state(0);
final TokenStream suffix = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER,
        options.withRange(tokens.start(0), tokens.endOffset())
                .withInitialModes(states.stack(state)));
return suffix.advance();
