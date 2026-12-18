#include <stdio.h>
int64_t an_auto(int64_t v0, int64_t v1);
int64_t an_main(void);
int64_t an_auto(int64_t v0, int64_t v1) {
    #line 1 "c-names.tiny"
    int64_t v2 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v1)));
    #line 1 "c-names.tiny"
    return v2;
}
int64_t an_main(void) {
    #line 2 "c-names.tiny"
    int64_t v0 = INT64_C(20);
    #line 2 "c-names.tiny"
    int64_t v1 = INT64_C(22);
    #line 2 "c-names.tiny"
    int64_t v2 = an_auto(v0, v1);
    #line 2 "c-names.tiny"
    return v2;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}
