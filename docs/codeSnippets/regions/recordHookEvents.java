final List<String> events = new ArrayList<>();
final ExecutionHooks hooks = new ExecutionHooks() {
    @Override
    public boolean wantsStatements() {
        return true;
    }

    @Override
    public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
        events.add("statement " + location.start() + " at depth " + context.depth());
    }

    @Override
    public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
        events.add("enter " + site.calleeName());
    }

    @Override
    public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
        events.add("exit " + site.calleeName());
    }
};
final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
context.statement(Span.of(0, 0, 8));
context.enterCall(new GuestCallSite("square", Span.of(0, 4, 8)));
try {
    context.statement(Span.of(0, 20, 30));
} finally {
    context.exitCall();
}
return String.join(", ", events);
