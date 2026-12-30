final HighlightFilter nestedBlocks = (context, range) -> context.syntax().tree().root().children().stream()
        .flatMap(block -> block.children().stream())
        .map(SyntaxNode::range)
        .toList();
final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .highlighting(classifier, nestedBlocks)
        .build();
