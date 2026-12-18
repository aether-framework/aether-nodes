@Test
@DisplayName("the diagnostic code declaration matches its lock file")
void checksCodeSpace() {
    CodeSpaceVerifier.assertValid(
            MoteCodes.class,
            Path.of("src/test/resources/aether-codes/MT/MoteCodes.codes"));
}
