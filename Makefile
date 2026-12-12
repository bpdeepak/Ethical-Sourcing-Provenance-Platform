# Put pinned CLI tools (.tools/bin) first on PATH for every recipe
export PATH := $(CURDIR)/.tools/bin:$(PATH)

.PHONY: tools test

tools:
	./scripts/tools.sh

test:
	./gradlew check
