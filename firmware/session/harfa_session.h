#ifndef HARFA_SESSION_H
#define HARFA_SESSION_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "harfa_link.h"
#include "harfa_proto.h"

typedef struct {
    harfa_device_info_t device_info;
    void (*get_config)(harfa_config_state_t *out);
    void (*get_battery)(harfa_battery_state_t *out);
} harfa_session_config_t;

typedef struct {
    harfa_session_config_t cfg;
    harfa_link_t *link;
    bool active;
    uint8_t proto_minor;
} harfa_session_t;

void harfa_session_init(harfa_session_t *s, harfa_link_t *link, const harfa_session_config_t *cfg);
void harfa_session_on_connect(harfa_session_t *s);
void harfa_session_on_disconnect(harfa_session_t *s);

uint8_t harfa_session_on_rx(harfa_session_t *s, const uint8_t *frame, size_t len);

#endif
