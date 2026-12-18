final SlotScope scope = SlotScope.function("loops");
scope.declare("outer", null, SlotKind.PRIMITIVE);
scope.close();
final Frame frame = new Frame(scope.layout(), null);
final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.UNLIMITED)
        .build();
final StatementCode inner = Codes.whileLoop(
        2, Codes.localLessThan(0, 10L), Codes.breakLoop(1));
final StatementCode outer = Codes.whileLoop(1, Codes.localLessThan(0, 10L),
        Codes.block(Codes.incrementLocal(0, 1L), inner));
final Completion completion = outer.execute(frame, context);
return completion + " outer=" + frame.getLong(0);
