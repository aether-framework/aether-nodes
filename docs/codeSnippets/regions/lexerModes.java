final ModeStack initial = ModeStack.of(new Interpolation(0));
final Lexer lexer = cx -> {
    if (cx.eat('{')) {
        cx.push(new Interpolation(1));
        return KINDS.kind(TinyKind.PLUS);
    }
    if (cx.eat('}')) {
        cx.pop();
        return KINDS.kind(TinyKind.PLUS);
    }
    cx.advanceCodePoint();
    return KINDS.kind(TinyKind.IDENT);
};
return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer,
        LexOptions.defaults().withInitialModes(initial)).size();
