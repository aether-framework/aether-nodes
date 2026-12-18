final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
final SourceUnit body = sources.addSynthetic(
        SourceText.of("<swap>", "tmp = "), "body of swap", null);
final SourceUnit expansion = sources.beginExpansion(
                root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
        .hygiene(HygieneMode.MIXED_SITE)
        .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
        .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
        .finish();
final HygieneTable table = HygieneTable.create(sources);
final int written = table.contextOf(expansion.id(), 0);
final Hygiene hygiene = HygienePolicy.mixedSite(table, namespace -> namespace == Namespace.LOCAL);
return (hygiene.normalize(written, Namespace.LOCAL) != SyntaxContext.ROOT) + " "
        + (hygiene.normalize(written, Namespace.ITEM) == SyntaxContext.ROOT);
