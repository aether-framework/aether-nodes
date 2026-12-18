ENTRY_OUTSIDE_SECTION(CodeSpec.of(
        "CF0001", Severity.ERROR, "entry outside a section", "entry {key} is not inside a section")),

UNPROCESSED_DIRECTIVE(CodeSpec.of(
        "CF0002", Severity.ERROR, "directive was not processed", "directive {directive} was not processed"));

@NotNull
static final CodeSpace SPACE = CodeSpace.numeric("CF")
        .displayName("conf")
        .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
        .build();

@NotNull
private final CodeSpec spec;

ConfCodes(@NotNull final CodeSpec spec) {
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
