# Put pinned CLI tools (.tools/bin) first on PATH for every recipe
export PATH := $(CURDIR)/.tools/bin:$(PATH)

.PHONY: tools test infra-up down token

tools:
	./scripts/tools.sh

test:
	./gradlew check

# Core infrastructure only; use `docker compose --profile full up -d --wait` for Grafana/OTel
infra-up:
	docker compose up -d --wait

down:
	docker compose down -v

# Usage: make token TOKEN_USER=officer@demo.esp
token:
	@./scripts/get-token.sh "$(TOKEN_USER)"
