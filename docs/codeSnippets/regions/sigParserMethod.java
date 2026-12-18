@NotNull
MethodSig method() {
    final TypeRef returnType = this.type();
    final String name = this.takeText(SigKind.IDENT);
    this.expect(SigKind.L_PAREN);
    final List<Param> parameters = this.separated(
            SigKind.COMMA, SigKind.R_PAREN, this.set(SigKind.IDENT), this::parameter);
    this.expect(SigKind.R_PAREN);
    return new MethodSig(returnType, name, parameters);
}

@NotNull
private Param parameter() {
    return new Param(this.type(), this.takeText(SigKind.IDENT));
}
