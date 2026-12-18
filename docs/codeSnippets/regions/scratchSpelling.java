final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("input", "value"));
final Span spelling;
final SourceUnit expanded;
try (ScratchBuffer scratch = sources.openScratch("pasted tokens", root.span(0, 5))) {
    spelling = scratch.append("joined");
    expanded = sources.beginExpansion(root.span(), "PASTE", ExpansionKind.FUNCTION_MACRO)
            .appendSpelled(spelling)
            .finish();
}
return expanded.text().asString();
