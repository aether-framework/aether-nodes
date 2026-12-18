final IndentationContinuation continuation = IndentationContinuation.builder()
        .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
        .commentLines(CommentSyntax.lineComments("#", ";"), IndentationContinuation.CommentLines.SKIP)
        .build();
final String joiner = continuation.joiner();
final boolean strips = continuation.stripsPieces();
final IndentationContinuation.BlankLines blanks = continuation.blankLines();
// joiner  -> "\n"
// strips  -> true
// blanks  -> CONTINUE_IF_FOLLOWED
