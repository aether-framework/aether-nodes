@NotNull
private Object call(@NotNull final MoteSyntax.Call call, @NotNull final Environment environment) {
    final List<Object> arguments = new ArrayList<>();
    for (final MoteSyntax.Expr argument : call.arguments()) {
        arguments.add(this.eval(argument, environment));
    }
    final MoteSyntax.Expr callee = Objects.requireNonNull(call.callee(), "checked callee");
    if (!(callee instanceof final MoteSyntax.Name name)) {
        final Object value = this.eval(callee, environment);
        throw this.mismatch("function name", value, callee.syntax().span());
    }
    final MoteSyntax.Function function = this.functions.get(name.name());
    if (function == null) {
        if ("print".equals(name.name())) {
            return this.print(arguments);
        }
        throw this.fail(
                MoteCodes.UNKNOWN_NAME,
                MoteCodes.UNKNOWN_NAME.message(Arg.symbol("name", name.name())),
                name.syntax().span());
    }
    final List<MoteSyntax.Param> parameters = function.params();
    if (parameters.size() != arguments.size()) {
        throw this.fail(
                MoteCodes.ARGUMENT_COUNT,
                MoteCodes.ARGUMENT_COUNT.message(
                        Arg.symbol("name", name.name()),
                        Arg.count("expected", parameters.size(), "argument", "arguments"),
                        Arg.number("actual", arguments.size())),
                call.syntax().span());
    }
    return this.invoke(name.name(), function, parameters, arguments, call.syntax().span());
}

@NotNull
private Object invoke(@NotNull final String name,
                      @NotNull final MoteSyntax.Function function,
                      @NotNull final List<MoteSyntax.Param> parameters,
                      @NotNull final List<Object> arguments,
                      @NotNull final Span callSpan) {
    this.context.enterCall(new GuestCallSite(name, callSpan));
    try {
        final Environment local = this.global.child();
        for (int index = 0; index < parameters.size(); index++) {
            final SyntaxToken parameter = Objects.requireNonNull(
                    parameters.get(index).name(), "checked parameter");
            final Binding binding = new Binding(false, arguments.get(index));
            if (!local.define(parameter.text(), binding)) {
                local.assign(parameter.text(), binding);
            }
        }
        final MoteSyntax.Block body = Objects.requireNonNull(
                function.body(), "checked function body");
        return this.eval(body, local);
    } finally {
        this.context.exitCall();
    }
}
