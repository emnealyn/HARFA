#ifndef HARFA_TUNING_H
#define HARFA_TUNING_H

#include <stdint.h>

#include "harfa_proto.h"

uint8_t harfa_effective_midi(const harfa_config_state_t *config, uint8_t string_id);

#endif
