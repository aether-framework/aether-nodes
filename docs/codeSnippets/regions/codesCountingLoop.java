final SlotScope scope = SlotScope.function("counter");
scope.declare("i", null, SlotKind.PRIMITIVE);
scope.close();
final Frame frame = new Frame(scope.layout(), null);
final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.UNLIMITED)
        .build();
final StatementCode loop = Codes.whileLoop(
        Codes.localLessThan(0, 10L),
        Codes.incrementLocal(0, 1L));
final Completion completion = loop.execute(frame, context);
return completion + " i=" + frame.getLong(0) + " steps=" + context.stepsUsed();
