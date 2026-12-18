final FormattingProvider provider = (context, options) ->
        context.text().asString().replaceAll(" +", " ");
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .formatting(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///format.words", "a  b\nc\n");
    final FileId file = analysis.fileId(VfsPath.of("mem:///format.words"));
    return analysis.format(file, null, FormattingOptions.defaults(), Cancellation.NONE).stream()
            .map(edit -> edit.range().start() + ".." + edit.range().end()
                    + " -> " + edit.newText().replace("\n", "\\n"))
            .toList();
}
