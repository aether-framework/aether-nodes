final Object node = new Object();
@SuppressWarnings({"rawtypes", "unchecked"})
final Attribute<Object, Integer>[] holder = new Attribute[1];
holder[0] = Attribute.of("depth", current -> holder[0].get(current));
try {
    holder[0].get(node);
} catch (final AttributeCycleException exception) {
    return exception.toDiagnostic().code().id();
}
throw new IllegalStateException("the cycle was not detected");
