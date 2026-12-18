if (isIdentifierStart(first)) {
    context.advance();
    while (isIdentifierPart(context.peek())) {
        context.advance();
    }
    return switch (context.lexeme()) {
        case "int" -> MiniCKind.KW_INT;
        case "return" -> MiniCKind.KW_RETURN;
        case "import" -> MiniCKind.KW_IMPORT;
        default -> MiniCKind.IDENT;
    };
}
