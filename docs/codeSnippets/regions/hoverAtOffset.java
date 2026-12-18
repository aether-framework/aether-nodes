final HoverProvider provider = (context, offset) -> {
    final SyntaxToken word = wordAt(context, offset);
    return word == null ? null : new Hover(
            word.range(), Markup.plaintext("word " + word.text()));
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .hover(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///hover.words", "a bcd a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///hover.words"));
    final Hover hover = analysis.hover(new FilePosition(file, 2), Cancellation.NONE);
    return hover.range().start() + ".." + hover.range().end()
            + " " + hover.contents().value();
}
