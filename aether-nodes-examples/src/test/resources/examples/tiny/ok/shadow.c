#include <stdio.h>
int64_t an_pick(int64_t v0);
int64_t an_main(void);
int64_t an_pick(int64_t v0) {
    #line 1 "shadow.tiny"
    int64_t v1 = INT64_C(1);
    #line 1 "shadow.tiny"
    int64_t v2 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v1)));
    #line 1 "shadow.tiny"
    int64_t v3 = INT64_C(2);
    #line 1 "shadow.tiny"
    int64_t v4 = ((int64_t)((uint64_t)(v2) * (uint64_t)(v3)));
    #line 1 "shadow.tiny"
    return v4;
}
int64_t an_main(void) {
    #line 2 "shadow.tiny"
    int64_t v0 = INT64_C(4);
    #line 2 "shadow.tiny"
    int64_t v1 = an_pick(v0);
    #line 2 "shadow.tiny"
    return v1;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}
