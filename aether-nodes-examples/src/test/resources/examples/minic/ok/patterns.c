int f(int x) { return x; }
int main(int a, int b) {
  swap!(a, b)
  int zero = sum!();
  int one = sum!(1);
  int three = sum!(1, 2, 3);
  int called = sum!(f(4), 5);
  return zero + one + three + called;
}
