final CommentSyntax comments = CommentSyntax.builder()
        .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
        .build();
final int afterSpace = comments.inlineCommentStart("k = v #c", 0, 8);
final int afterEquals = comments.inlineCommentStart("k=#c", 0, 4);
// afterSpace  -> 6
// afterEquals -> 4
