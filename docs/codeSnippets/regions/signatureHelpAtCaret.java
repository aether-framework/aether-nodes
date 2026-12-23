final Signature max = Signature.builder()
        .text("max(").parameter("a: int").text(", ").parameter("b: int").text(")")
        .build();
final SignatureHelpProvider provider = (context, offset, trigger) -> {
    final String before = context.text().asString().substring(0, offset);
    final int call = before.lastIndexOf("max(");
    if (call < 0 || before.indexOf(')', call) >= 0) {
        return null;
    }
    final long commas = before.substring(call).chars()
            .filter(character -> character == ',').count();
    final SignatureHelp help = SignatureHelp.of(List.of(max), 0);
    return commas < max.parameters().size() ? help.withActiveParameter((int) commas) : help;
};
final LanguageFeatures features = LanguageFeatures.builder("words")
        .syntax(SYNTAX)
        .signatureHelp(provider, Set.of('(', ','))
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///signature.words", "max(1, ");
    final FileId file = analysis.fileId(VfsPath.of("mem:///signature.words"));
    final SignatureHelp help = analysis.signatureHelp(
            new FilePosition(file, 7), SignatureHelpTrigger.character(','), Cancellation.NONE);
    return help.signatures().getFirst().label() + " " + help.activeParameter();
}
