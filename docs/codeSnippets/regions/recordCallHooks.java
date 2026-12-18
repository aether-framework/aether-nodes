final List<String> events = new ArrayList<>();
final ExecutionHooks hooks = new ExecutionHooks() {
    @Override
    public void onCallEnter(@NotNull final ExecutionContext context,
                            @NotNull final GuestCallSite site) {
        events.add("enter " + site.calleeName());
    }

    @Override
    public void onCallExit(@NotNull final ExecutionContext context,
                           @NotNull final GuestCallSite site) {
        events.add("exit " + site.calleeName());
    }
};
final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
context.enterCall(new GuestCallSite("square", Span.of(0, 4, 8)));
context.exitCall();
return String.join(", ", events);
