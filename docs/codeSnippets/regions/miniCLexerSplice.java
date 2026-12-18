if (first == '\\' && (context.peek(1) == '\r' || context.peek(1) == '\n')) {
    context.advance();
    final int terminator = context.advance();
    if (terminator == '\r' && context.peek() == '\n') {
        context.advance();
    }
    return MiniCKind.SPLICE;
}
if (first == '\r' || first == '\n') {
    context.advance();
    if (first == '\r' && context.peek() == '\n') {
        context.advance();
    }
    return MiniCKind.NEWLINE;
}
