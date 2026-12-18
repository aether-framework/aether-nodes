final ProceduralMacro first = new ProceduralMacro() {
    @NotNull
    @Override
    public String name() {
        return "FIRST";
    }

    @NotNull
    @Override
    public InvocationShape shape() {
        return InvocationShape.PARENTHESIZED;
    }

    @NotNull
    @Override
    public MacroResult expand(@NotNull final MacroInvocation invocation,
            @NotNull final TokenEmitter output) {
        output.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
        return MacroResult.expanded();
    }
};
return runProcedural("FIRST(a,b)", first);
