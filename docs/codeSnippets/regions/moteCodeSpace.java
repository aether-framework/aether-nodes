@NotNull
static final CodeSpace SPACE = CodeSpace.numeric("MT")
        .displayName("Mote")
        .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
        .build();

@NotNull
private final CodeSpec spec;

MoteCodes(@NotNull final CodeSpec spec) {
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
