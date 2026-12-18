@NotNull
public Parsed parse(@NotNull final PreprocessRequest request) {
    Objects.requireNonNull(request, "request");
    final ExpandedTokens expanded = this.preprocessor.run(request, this.predefined);
    final TokenBuffer buffer = expanded.toTokenBuffer(
            MiniCKind.KINDS.kind(MiniCKind.WHITESPACE), request.cancellation());
    final SyntaxTree tree = LANGUAGE.parse(buffer, request.diagnostics(), request.cancellation());
    return new Parsed(expanded, tree);
}
