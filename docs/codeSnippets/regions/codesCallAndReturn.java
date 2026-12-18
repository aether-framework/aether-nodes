final SlotScope scope = SlotScope.function("caller");
scope.close();
final Frame frame = new Frame(scope.layout(), null);
final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.UNLIMITED)
        .build();
final GuestCallSite callSite = new GuestCallSite("square", Span.of(0, 0, 0));
final Object result = Codes.call(callSite, (callee, active) -> {
    active.step();
    return 49L;
}).execute(frame, context);
return result + " depth=" + context.depth() + " steps=" + context.stepsUsed();
