#include "harfa_tuning.h"
#include "test_check.h"

static void test_natural_tuning(void)
{
    static const uint8_t expected[HARFA_STRING_COUNT] = {
        36, 38, 40, 41, 43, 45, 47, 48, 50, 52, 53, 55, 57, 59, 60};
    const harfa_config_state_t config = {0, {0}, 2};
    uint8_t i;

    for (i = 0; i < HARFA_STRING_COUNT; i++) {
        CHECK(harfa_effective_midi(&config, i) == expected[i]);
    }
}

static void test_lever_changes_only_its_step(void)
{
    harfa_config_state_t config = {0, {0}, 2};

    config.lever[5] = 1;
    CHECK(harfa_effective_midi(&config, 5) == 46);
    CHECK(harfa_effective_midi(&config, 12) == 58);
    CHECK(harfa_effective_midi(&config, 4) == 43);
    CHECK(harfa_effective_midi(&config, 6) == 47);

    config.lever[5] = -1;
    CHECK(harfa_effective_midi(&config, 5) == 44);
}

static void test_extremes(void)
{
    harfa_config_state_t config = {-1, {-1, 0, 0, 0, 0, 0, 0}, 2};

    CHECK(harfa_effective_midi(&config, 0) == 23);
    config.octave_shift = 1;
    config.lever[0] = 1;
    CHECK(harfa_effective_midi(&config, 14) == 73);
}

int main(void)
{
    test_natural_tuning();
    test_lever_changes_only_its_step();
    test_extremes();
    return report();
}
