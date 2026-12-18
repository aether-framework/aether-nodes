final TriviaPolicy policy = run -> {
    int offset = 0;
    for (int piece = 0; piece < run.pieceCount(); piece++) {
        if (run.kind(piece).equals(kind(TinyKind.DOC))) {
            return offset;
        }
        offset += run.text(piece).length();
    }
    return run.length();
};
final SyntaxTree tree = parse("a /// docs\nb", policy);
return tree.root().tokens().get(1).leadingTrivia().stream().map(SyntaxTrivia::text).toList();
