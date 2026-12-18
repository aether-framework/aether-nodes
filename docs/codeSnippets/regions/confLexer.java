@NotNull
@Override
public ConfKind next(@NotNull final LexContext cx) {
    Objects.requireNonNull(cx, "cx");
    if (newline(cx)) {
        if (cx.mode() instanceof ValueMode) {
            cx.pop();
        }
        return ConfKind.NEWLINE;
    }
    if (cx.eatWhile(CharClass.HORIZONTAL_SPACE) > 0) {
        return ConfKind.WHITESPACE;
    }
    if (cx.mode() instanceof ValueMode) {
        value(cx);
        cx.checkTextFlowControl("value");
        return ConfKind.VALUE_TEXT;
    }
    if (cx.eat('#')) {
        restOfLine(cx);
        cx.checkTextFlowControl("comment");
        return ConfKind.COMMENT;
    }
    if (cx.eat('@')) {
        restOfLine(cx);
        return ConfKind.DIRECTIVE;
    }
    if (cx.eat('[')) {
        return ConfKind.L_BRACKET;
    }
    if (cx.eat(']')) {
        return ConfKind.R_BRACKET;
    }
    if (cx.eat('=')) {
        cx.push(new ValueMode());
        return ConfKind.EQ;
    }
    if (cx.eatIf(CharClass.ASCII_IDENT_START)) {
        cx.eatWhile(KEY_PART);
        return ConfKind.KEY;
    }
    cx.advanceCodePoint();
    cx.error(
            LexCodes.UNEXPECTED_CHARACTER,
            LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", cx.lexeme())));
    return ConfKind.UNKNOWN;
}
