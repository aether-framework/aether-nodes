final ModeStack base = ModeStack.of(new Interpolation(0));
final ModeTable states = ModeTable.create(base);
final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(states);
final TokenBuffer original = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
final TokenBuffer relexed = Tokenizer.relexFrom(original, 0, states.stack(original.state(0)),
        LEXER, options);
return relexed.dump();
