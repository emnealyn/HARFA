#include "harfa_tuning.h"

#define SEMITONES_PER_OCTAVE 12

static const uint8_t step_semitones[HARFA_LEVER_COUNT] = {0, 2, 4, 5, 7, 9, 11};

uint8_t harfa_effective_midi(const harfa_config_state_t *config, uint8_t string_id){
    unsigned step = string_id % HARFA_LEVER_COUNT;
    int octave = config->base_octave + (int)(string_id / HARFA_LEVER_COUNT) + config->octave_shift;

    return (uint8_t)((octave + 1) * SEMITONES_PER_OCTAVE + step_semitones[step] + config->lever[step]);
}
