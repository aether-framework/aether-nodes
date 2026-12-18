final BackslashContinuation continuation = BackslashContinuation.builder()
        .joiner(" ")
        .skipCommentLines(CommentSyntax.lineComments("#", ";"))
        .stripLeadingWhitespace(true)
        .build();
final String joiner = continuation.joiner();
final boolean strips = continuation.stripsLeadingWhitespace();
final List<String> comments = continuation.skippedComments().lineCommentPrefixes();
// joiner   -> " "
// strips   -> true
// comments -> ["#", ";"]
