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
final InferenceVar element = table.newVar(0);
final Ty variable = structure.fromVariable(element);
final Ty listOfVariable = new Ty(null, "List", List.of(variable));
final Ty listOfInt = new Ty(null, "List", List.of(new Ty(null, "Int", List.of())));
final Unifier<Ty> unifier = Unifier.of(table, structure);
unifier.unify(listOfVariable, listOfInt);
final Ty resolved = unifier.resolve(listOfVariable);
final String answer = resolved.name() + "<" + resolved.args().getFirst().name() + ">";
