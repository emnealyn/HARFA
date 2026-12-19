CC = gcc
PROTO_DIR = ../../protocol/v3
CFLAGS = -std=c99 -Wall -Wextra -Wpedantic -Werror -O2 -I.. -I$(PROTO_DIR)

BUILD = build
TARGET = $(BUILD)/test_link
SOURCES = ../harfa_link.c $(PROTO_DIR)/harfa_proto.c test_link.c
HEADERS = ../harfa_link.h $(PROTO_DIR)/harfa_proto.h

.PHONY: all test clean

all: $(TARGET)

$(TARGET): $(SOURCES) $(HEADERS)
	mkdir -p $(BUILD)
	$(CC) $(CFLAGS) -o $@ $(SOURCES)

test: $(TARGET)
	./$(TARGET)

clean:
	rm -rf $(BUILD)
