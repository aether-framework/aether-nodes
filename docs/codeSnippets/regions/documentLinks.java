final DocumentLinkProvider provider = context -> List.of(new DocumentLink(
        de.splatgames.aether.nodes.source.text.TextRange.of(0, 1),
        VfsPath.of("mem:///defs/a.blocks"), null, "Open declaration"));
final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .links(provider)
        .build();
try (AnalysisHost host = AnalysisHost.builder(features).build()) {
    final Analysis analysis = open(host, "mem:///links.blocks", "a");
    final FileId file = analysis.fileId(VfsPath.of("mem:///links.blocks"));
    final DocumentLink link = analysis.links(file, Cancellation.NONE).getFirst();
    return link.target().value();
}
