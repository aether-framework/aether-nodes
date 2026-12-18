final CommentSyntax comments = CommentSyntax.builder()
        .lineComment("#")
        .lineComment(";")
        .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
        .build();
final LineFormat format = LineFormat.builder()
        .continuation(Continuation.backslash())
        .comments(comments)
        .sections(SectionSyntax.brackets())
        .entries(EntrySyntax.builder().delimiter("=").inlineComments(comments).build())
        .build();
final SourceUnit unit = SourceUnit.standalone(
        SourceText.of("app.conf", "[server]\nhost = example.org\nport = 8080 ; default\n"));
final Diagnostics diagnostics = Diagnostics.create();
final List<String> seen = new ArrayList<>();
for (final ClassifiedLine line : format.readAll(unit, diagnostics)) {
    switch (line.shape()) {
        case LineShape.Section section -> seen.add("section " + line.text(section.name()));
        case LineShape.Entry entry when entry.value() != null ->
                seen.add(line.text(entry.key()) + " -> " + line.text(entry.value()));
        default -> { }
    }
}
// seen -> ["section server", "host -> example.org", "port -> 8080"]
