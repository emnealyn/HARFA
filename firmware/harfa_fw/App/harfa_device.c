#include "harfa_device.h"

#include "stm32wbxx_ll_system.h"

uint32_t harfa_device_id(void){
    return LL_FLASH_GetUDN();
}

harfa_device_info_t harfa_device_info(void){
    harfa_device_info_t info = {
        .proto_major = HARFA_PROTO_VERSION_MAJOR,
        .proto_minor = HARFA_PROTO_VERSION_MINOR,
        .fw_major = HARFA_FW_VERSION_MAJOR,
        .fw_minor = HARFA_FW_VERSION_MINOR,
        .fw_patch = HARFA_FW_VERSION_PATCH,
        .hw_rev = HARFA_HW_REV,
        .string_count = HARFA_STRING_COUNT,
        .caps = HARFA_DEVICE_CAPS,
        .device_id = harfa_device_id(),
    };

    return info;
}