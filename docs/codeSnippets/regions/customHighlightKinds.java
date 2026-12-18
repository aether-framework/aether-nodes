final HighlightKind domainType = HighlightKind.custom("domainType", HighlightKind.TYPE);
final LanguageFeatures features = LanguageFeatures.builder("blocks")
        .syntax(SYNTAX)
        .customHighlightKinds(List.of(domainType))
        .build();
final HighlightLegend legend = features.highlightLegend();
return domainType.name() + "@" + legend.indexOf(domainType);
