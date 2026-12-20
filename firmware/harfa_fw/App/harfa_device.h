#ifndef HARFA_DEVICE_H
#define HARFA_DEVICE_H

#include <stdbool.h>
#include <stdint.h>

#include "harfa_proto.h"

#define HARFA_FW_VERSION_MAJOR 0u
#define HARFA_FW_VERSION_MINOR 1u
#define HARFA_FW_VERSION_PATCH 0u
#define HARFA_HW_REV 0u
#define HARFA_DEVICE_CAPS (HARFA_CAP_LEDS | HARFA_CAP_BATTERY | HARFA_CAP_LESSON)

#define HARFA_STACK_VERSION_MAJOR 1u
#define HARFA_STACK_VERSION_MINOR 25u
#define HARFA_STACK_VERSION_SUB 0u

bool harfa_device_stack_supported(void);
uint32_t harfa_device_id(void);
harfa_device_info_t harfa_device_info(void);

#endif