final FormattingProvider provider = (context, options) ->
        context.text().asString().replaceAll(" +", " ");
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .formatting(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///range-format.words", "a  b\nx\nc  d\n");
    final FileId file = analysis.fileId(VfsPath.of("mem:///range-format.words"));
    return analysis.format(file, TextRange.of(8, 9),
                    FormattingOptions.defaults(), Cancellation.NONE).stream()
            .map(edit -> edit.range().start() + ".." + edit.range().end()
                    + " -> " + edit.newText().replace("\n", "\\n"))
            .toList();
}
