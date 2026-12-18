record Ty(@Nullable InferenceVar variable, @NotNull String name, @NotNull List<Ty> args) {
}
final TypeStructure<Ty> structure = new TypeStructure<>() {
    @Nullable
    @Override
    public InferenceVar asVariable(@NotNull final Ty type) {
        return type.variable();
    }

    @NotNull
    @Override
    public Ty fromVariable(@NotNull final InferenceVar variable) {
        return new Ty(variable, "", List.of());
    }

    @Override
    public boolean sameShape(@NotNull final Ty a, @NotNull final Ty b) {
        return a.name().equals(b.name()) && a.args().size() == b.args().size();
    }

    @Override
    public int arity(@NotNull final Ty type) {
        return type.args().size();
    }

    @NotNull
    @Override
    public Ty child(@NotNull final Ty type, final int index) {
        return type.args().get(index);
    }

    @NotNull
    @Override
    public Ty withChildren(@NotNull final Ty type,
                           @NotNull @Unmodifiable final List<Ty> children) {
        return new Ty(null, type.name(), children);
    }
};
final UnificationTable<Ty> table = UnificationTable.create();
final InferenceVar variable = table.newVar(0);
final Ty intType = new Ty(null, "Int", List.of());
final Ty boolType = new Ty(null, "Bool", List.of());
final Ty variableType = structure.fromVariable(variable);
final Ty expected = switch (scenario) {
    case "unified" -> intType;
    case "mismatch" -> new Ty(null, "Pair", List.of(intType, intType));
    case "infinite" -> variableType;
    default -> new Ty(null, "Pair", List.of(intType, intType));
};
final Ty found = switch (scenario) {
    case "unified" -> intType;
    case "mismatch" -> new Ty(null, "Pair", List.of(boolType, intType));
    case "infinite" -> new Ty(null, "List", List.of(variableType));
    default -> new Ty(null, "Pair", List.of(
            new Ty(null, "Int", List.of()), new Ty(null, "Int", List.of())));
};
final int limit = scenario.equals("tooLarge") ? 1 : Unifier.DEFAULT_MAX_NODES;
final UnifyResult<Ty> result = Unifier.of(table, structure, limit).unify(expected, found);
final String answer = switch (result) {
    case UnifyResult.Unified<Ty> ignored -> "unified";
    case UnifyResult.Mismatch<Ty>(final Ty innerExpected, final Ty innerFound, _, _) ->
            innerExpected.name() + " != " + innerFound.name();
    case UnifyResult.InfiniteType<Ty>(final Ty recursive, _) ->
            "infinite ?" + recursive.variable().index();
    case UnifyResult.TooLarge<Ty>(final int maximum) -> "limit " + maximum;
};
