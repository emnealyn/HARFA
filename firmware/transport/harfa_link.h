#ifndef HARFA_LINK_H
#define HARFA_LINK_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "harfa_proto.h"

#define HARFA_LINK_QUEUE_CAP 16u
#define HARFA_ADV_NAME_LEN 10u

typedef struct {
    uint8_t data[HARFA_MAX_FRAME_SIZE];
    uint8_t len;
    uint8_t type;
} harfa_link_frame_t;

typedef struct {
    harfa_link_frame_t queue[HARFA_LINK_QUEUE_CAP];
    uint8_t count;
    uint8_t tx_seq;
    bool connected;
    bool notify_enabled;
    bool tx_blocked;
} harfa_link_t;

void harfa_link_init(harfa_link_t *l);
void harfa_link_on_connect(harfa_link_t *l);
void harfa_link_on_disconnect(harfa_link_t *l);
void harfa_link_on_cccd(harfa_link_t *l, bool enabled);

uint8_t harfa_link_on_rx(harfa_link_t *l, const uint8_t *frame, size_t len);

bool harfa_link_send(harfa_link_t *l, const harfa_msg_t *msg);
const harfa_link_frame_t *harfa_link_peek(const harfa_link_t *l);
void harfa_link_pop(harfa_link_t *l);
void harfa_link_on_tx_busy(harfa_link_t *l);
void harfa_link_on_tx_pool_available(harfa_link_t *l);

void harfa_format_adv_name(uint32_t device_id, char out[HARFA_ADV_NAME_LEN + 1]);

#endif
