enum Label {
    PARENT,
    NAMED_IMPORT,
    STAR_IMPORT
}
final ResolutionPolicy<Label> lexical = ResolutionPolicy.of(Label.class,
        PathPattern.label(Label.PARENT).star()
                .then(PathPattern.anyOf(Label.NAMED_IMPORT, Label.STAR_IMPORT).optional()),
        LabelOrder.builder(Label.class)
                .declarationsWith()
                .tier(Label.NAMED_IMPORT)
                .tier(Label.STAR_IMPORT)
                .tier(Label.PARENT)
                .build());
return lexical.stateCount() + " "
        + lexical.accepts(List.of(Label.PARENT, Label.PARENT, Label.NAMED_IMPORT)) + " "
        + lexical.accepts(List.of(Label.NAMED_IMPORT, Label.PARENT));
