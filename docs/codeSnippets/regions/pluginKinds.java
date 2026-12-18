final KindRegistry registry = KindRegistry.create();
final EnumKinds<CalcKind> base = registry.register("calc", CalcKind.class);
final SyntaxKind power = registry.register("calc.power", "STAR_STAR", KindSpec.fixed("**"));
final Vocabulary vocabulary = base.vocabulary()
        .toBuilder()
        .include(KindSet.of(power))
        .build();
final List<String> punctuation = new ArrayList<>();
for (final SyntaxKind kind : vocabulary.punctuation()) {
    punctuation.add(Objects.requireNonNull(kind.fixedText()));
}
// ["**", "+", "-", "*", "(", ")"]
return List.copyOf(punctuation);
