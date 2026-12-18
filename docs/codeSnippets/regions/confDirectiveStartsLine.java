public boolean startsLine() {
    final SyntaxToken token = this.token();
    if (token == null) {
        return false;
    }
    final SyntaxToken previous = token.previousToken();
    if (previous == null) {
        return true;
    }
    for (final SyntaxTrivia trivia : token.leadingTrivia()) {
        if (trivia.kind().equals(ConfKind.KINDS.kind(ConfKind.NEWLINE))) {
            return true;
        }
    }
    for (final SyntaxTrivia trivia : previous.trailingTrivia()) {
        if (trivia.kind().equals(ConfKind.KINDS.kind(ConfKind.NEWLINE))) {
            return true;
        }
    }
    return false;
}
