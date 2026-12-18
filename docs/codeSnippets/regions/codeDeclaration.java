@SuppressWarnings("ImmutableEnumChecker")
enum DeclaredCodes implements CodeDeclaration {

    MISSING(CodeSpec.of("DC0001", Severity.ERROR, "missing value")),

    INVALID(CodeSpec.of("DC0002", Severity.ERROR, "invalid value", "value {value} is invalid"));

    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("DC").build();

    @NotNull
    private final CodeSpec spec;

    DeclaredCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
    }

    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}

final Message message = DeclaredCodes.INVALID.message(Arg.code("value", "?"));
return DeclaredCodes.INVALID + ": " + message.toPlainString();
