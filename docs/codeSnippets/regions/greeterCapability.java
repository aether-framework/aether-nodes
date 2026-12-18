@FunctionalInterface
public interface Greeter extends Capability {

    @NotNull
    String greet(@NotNull final String name);
}
