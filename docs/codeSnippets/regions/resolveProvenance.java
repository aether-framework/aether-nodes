final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("macro.mc", "F(value)"));
final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
        .appendCopied(root.span(2, 7), SegmentRole.ARGUMENT)
        .finish();
final ResolvedSpan resolved = Provenance.resolve(expanded.span(), sources);
return resolved.display() + " " + resolved.frames().getFirst().kind();
