#define WRAP(a, b) { int tmp = 0; swap!(a, b) }
int tmp = 1;
int main(int x) {
  WRAP(tmp, x)
  return tmp;
}
