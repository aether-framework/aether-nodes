#include <stdio.h>
int64_t an_main(void);
int64_t an_twice(int64_t v0);
int64_t an_main(void) {
    #line 1 "forward-call.tiny"
    int64_t v0 = INT64_C(21);
    #line 1 "forward-call.tiny"
    int64_t v1 = an_twice(v0);
    #line 1 "forward-call.tiny"
    return v1;
}
int64_t an_twice(int64_t v0) {
    #line 2 "forward-call.tiny"
    int64_t v1 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v0)));
    #line 2 "forward-call.tiny"
    return v1;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}
