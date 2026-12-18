final MethodHandle parse = MethodHandles.lookup().findStatic(
        Integer.class, "parseInt", MethodType.methodType(int.class, String.class));
@SuppressWarnings("unchecked")
final ToIntFunction<String> parser = Trampolines.implement(
        DefinerAnchor.framework(), ToIntFunction.class,
        parse.asType(MethodType.methodType(int.class, Object.class)));
return parser.applyAsInt("42");
