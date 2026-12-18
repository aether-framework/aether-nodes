final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("macro.cfg", "name"));
final SourceUnit expanded = sources.beginExpansion(root.span(), "WRAP", ExpansionKind.OBJECT_MACRO)
        .appendSynthesized("[")
        .appendCopied(root.span(), SegmentRole.DEFINITION)
        .appendSynthesized("]")
        .finish();
return expanded.text().asString();
