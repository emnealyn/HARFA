#ifndef HARFA_SESSION_H
#define HARFA_SESSION_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "harfa_link.h"
#include "harfa_proto.h"

#define HARFA_BATTERY_PERCENT_INTERVAL_MS 30000u

typedef struct {
    harfa_device_info_t device_info;
    void (*get_config)(harfa_config_state_t *out);
    void (*get_battery)(harfa_battery_state_t *out);
    void (*set_leds)(uint16_t mask, uint8_t mode);
    void (*lesson_feedback)(uint8_t result);
} harfa_session_config_t;

typedef struct {
    bool active;
    bool paused;
    uint16_t total_steps;
    uint16_t step_mask;
} harfa_lesson_t;

typedef struct {
    harfa_session_config_t cfg;
    harfa_link_t *link;
    bool active;
    uint8_t proto_minor;
    harfa_lesson_t lesson;
    uint8_t requested_states;
    harfa_config_state_t sent_config;
    harfa_battery_state_t sent_battery;
    uint32_t battery_sent_ms;
} harfa_session_t;

void harfa_session_init(harfa_session_t *s, harfa_link_t *link, const harfa_session_config_t *cfg);
void harfa_session_on_connect(harfa_session_t *s);
void harfa_session_on_disconnect(harfa_session_t *s);

uint8_t harfa_session_on_rx(harfa_session_t *s, const uint8_t *frame, size_t len, uint32_t now_ms);

void harfa_session_string_played(harfa_session_t *s, uint8_t string_id, uint16_t t_ms);
void harfa_session_hardware_error(harfa_session_t *s);
void harfa_session_poll(harfa_session_t *s, uint32_t now_ms);

#endif
