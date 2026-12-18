final LineClassifier classifier = LineClassifier.of(
        CommentSyntax.lineComments("#"),
        SectionSyntax.brackets(),
        EntrySyntax.delimiters("="));
final String commentText = "# generated";
final String sectionText = "[server]";
final String entryText = "host = example.org";
final LineShape.Comment comment = (LineShape.Comment) classifier.classify(
        commentText, 0, commentText.length(), LineProblemSink.ignoring());
final LineShape.Section section = (LineShape.Section) classifier.classify(
        sectionText, 0, sectionText.length(), LineProblemSink.ignoring());
final LineShape.Entry entry = (LineShape.Entry) classifier.classify(
        entryText, 0, entryText.length(), LineProblemSink.ignoring());
final String body = commentText.substring(comment.body().start(), comment.body().end());
final String name = sectionText.substring(section.name().start(), section.name().end());
final String key = entryText.substring(entry.key().start(), entry.key().end());
final TextRange valueRange = Objects.requireNonNull(entry.value());
final String value = entryText.substring(valueRange.start(), valueRange.end());
// body  -> "generated"
// name  -> "server"
// key   -> "host"
// value -> "example.org"
