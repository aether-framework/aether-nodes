try {
    return CapabilitySet.none().require(Greeter.class).greet("guest");
} catch (final CapabilityDeniedException denied) {
    return denied.capability().getSimpleName() + " denied";
}
