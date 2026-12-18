@NotNull
private TypeRef type() {
    final StringBuilder name = new StringBuilder(this.takeText(SigKind.IDENT));
    while (this.eat(SigKind.DOT)) {
        name.append('.').append(this.takeText(SigKind.IDENT));
    }

    final List<TypeRef> arguments;
    if (this.at(SigKind.LT)) {
        try (final NestingScope nesting = this.nest()) {
            if (nesting.overflowed()) {
                arguments = List.of();
            } else {
                this.bump();
                arguments = this.separated(
                        SigKind.COMMA, SigKind.GT, this.set(SigKind.IDENT), this::type);
                this.expect(SigKind.GT);
            }
        }
    } else {
        arguments = List.of();
    }

    final int[] dimensions = {0};
    while (this.eat(SigKind.L_BRACKET)) {
        this.expect(SigKind.R_BRACKET);
        dimensions[0]++;
    }
    return new TypeRef(name.toString(), arguments, dimensions[0]);
}
