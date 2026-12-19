CC = gcc
PROTO_DIR = ../../protocol/v3
LINK_DIR = ../../transport
CFLAGS = -std=c99 -Wall -Wextra -Wpedantic -Werror -O2 -I.. -I$(LINK_DIR) -I$(PROTO_DIR)

BUILD = build
TUNING = $(BUILD)/test_tuning
SESSION = $(BUILD)/test_session
TUNING_SOURCES = ../harfa_tuning.c test_tuning.c
SESSION_SOURCES = ../harfa_session.c ../harfa_tuning.c $(LINK_DIR)/harfa_link.c $(PROTO_DIR)/harfa_proto.c test_session.c
HEADERS = test_check.h ../harfa_tuning.h ../harfa_session.h $(LINK_DIR)/harfa_link.h $(PROTO_DIR)/harfa_proto.h

.PHONY: all test clean

all: $(TUNING) $(SESSION)

$(TUNING): $(TUNING_SOURCES) $(HEADERS)
	mkdir -p $(BUILD)
	$(CC) $(CFLAGS) -o $@ $(TUNING_SOURCES)

$(SESSION): $(SESSION_SOURCES) $(HEADERS)
	mkdir -p $(BUILD)
	$(CC) $(CFLAGS) -o $@ $(SESSION_SOURCES)

test: all
	./$(TUNING)
	./$(SESSION)

clean:
	rm -rf $(BUILD)
