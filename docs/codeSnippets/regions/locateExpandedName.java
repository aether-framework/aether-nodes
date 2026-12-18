final SourceMap sources = SourceMap.create();
final SourceUnit root = sources.addRoot(SourceText.of("input", "F(a) body"));
final SourceUnit expanded = sources.beginExpansion(root.span(0, 4), "F",
                ExpansionKind.FUNCTION_MACRO)
        .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
        .appendCopied(root.span(5, 9), SegmentRole.DEFINITION)
        .finish();
final Span argument = expanded.span(0, 1);
final Span body = expanded.span(1, 5);
return sources.fileLocation(argument) + " " + sources.immediateCaller(body) + " "
        + sources.isInDefinitionBody(body);
