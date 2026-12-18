enum Ns implements Namespace {
    VALUE,
    FUNCTION {
        @Override
        public boolean allowsOverloads() {
            return true;
        }
    }
}
record Var(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
}
final Symbol value = new Var(Name.of("count"), Ns.VALUE);
final Symbol function = new Var(Name.of("count"), Ns.FUNCTION);
return function.namespace().displayName() + " " + value.name();
