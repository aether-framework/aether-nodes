final CommentSyntax comments = CommentSyntax.builder()
        .lineComment("#")
        .lineComment("//")
        .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
        .build();
final int hashLength = comments.lineCommentPrefixLength("# value", 0, 7);
final int slashLength = comments.lineCommentPrefixLength("// value", 0, 8);
final boolean indented = comments.isCommentLine("  # value", 0, 9);
// hashLength  -> 1
// slashLength -> 2
// indented    -> true
