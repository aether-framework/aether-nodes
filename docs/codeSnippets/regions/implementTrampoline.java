final MethodHandle add = MethodHandles.lookup().findStatic(
        Math.class, "addExact", MethodType.methodType(int.class, int.class, int.class));
final IntBinaryOperator operator = Trampolines.implement(
        DefinerAnchor.framework(), IntBinaryOperator.class, add);
return operator.applyAsInt(40, 2);
