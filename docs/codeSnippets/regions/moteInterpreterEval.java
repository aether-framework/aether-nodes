@NotNull
private Object eval(@NotNull final MoteSyntax.Expr expression,
                    @NotNull final Environment environment) {
    this.context.step();
    return switch (expression) {
        case MoteSyntax.Literal literal -> this.literal(literal);
        case MoteSyntax.Name name -> this.name(name, environment);
        case MoteSyntax.Paren parenthesized -> this.eval(
                Objects.requireNonNull(
                        parenthesized.inner(), "checked parenthesized expression"),
                environment);
        case MoteSyntax.Prefix prefix -> this.prefix(prefix, environment);
        case MoteSyntax.Binary binary -> this.binary(binary, environment);
        case MoteSyntax.Assign assignment -> this.assign(assignment, environment);
        case MoteSyntax.Call call -> this.call(call, environment);
        case MoteSyntax.Block block -> this.items(block.items(), environment.child());
        case MoteSyntax.If conditional -> this.conditional(conditional, environment);
        case MoteSyntax.While loop -> this.loop(loop, environment);
    };
}
