@NotNull
private static LineKind value(@NotNull final LexContext cx) {
    if (newline(cx)) {
        cx.pop();
        return LineKind.NEWLINE;
    }
    if (cx.eatIf(CharClass.HORIZONTAL_SPACE)) {
        cx.eatWhile(CharClass.HORIZONTAL_SPACE);
        return LineKind.WHITESPACE;
    }
    if (cx.eat("${")) {
        cx.push(new LineMode.Interpolation());
        return LineKind.DOLLAR_BRACE;
    }
    if (cx.eat('$')) {
        cx.eatWhile(VALUE_TEXT);
        return LineKind.TEXT;
    }
    cx.eatWhile(VALUE_TEXT);
    return LineKind.TEXT;
}
