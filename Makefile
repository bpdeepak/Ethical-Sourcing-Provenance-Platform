CHART_FLAGS := $(shell ./scripts/chart-flags.sh)

# Put pinned CLI tools (.tools/bin) first on PATH for every recipe
export PATH := $(CURDIR)/.tools/bin:$(PATH)

.PHONY: tools tools-check test infra-up up up-full smoke logs down token kind-up kind-deploy kind-smoke kind-down dev chart-check seed frontend-dev

tools:
	./scripts/tools.sh

# Exercises the macOS branch of tools.sh on this machine, Linux included, by faking uname
tools-check:
	bash ./scripts/tools-check.sh

test:
	./gradlew check

# Core infrastructure only; use `docker compose --profile full up -d --wait` for Grafana/OTel
infra-up:
	docker compose up -d --wait

# Whole stack (infra + gateway + supplier + provenance); .env is created from the template on first run
up:
	test -f .env || cp .env.example .env
	docker compose up -d --build --wait

# Adds Grafana/Tempo and turns on OTel export in the services
up-full:
	test -f .env || cp .env.example .env
	ESP_OTEL_ENABLED=true docker compose --profile full up -d --build --wait

smoke:
	./scripts/smoke.sh http://localhost:$${GATEWAY_HOST_PORT:-8080} http://localhost:$${KEYCLOAK_HOST_PORT:-8180} compose http://localhost:$${FRONTEND_HOST_PORT:-8090}

logs:
	docker compose logs -f --tail=100

# Idempotent demo data (four suppliers and the cotton-to-garment chain); needs the stack up
seed:
	./scripts/seed-demo.sh http://localhost:$${GATEWAY_HOST_PORT:-8080} http://localhost:$${KEYCLOAK_HOST_PORT:-8180}

# Vite dev server on :5173; /api proxies to the Compose gateway on GATEWAY_HOST_PORT (see vite.config.ts)
frontend-dev:
	cd frontend && npm run dev

# The full profile is named so otel-lgtm, started by up-full, is stopped too.
down:
	docker compose --profile full down -v

# Usage: make token TOKEN_USER=officer@demo.esp
token:
	@./scripts/get-token.sh "$(TOKEN_USER)"

# kind: ENV_FILE=<path> overrides the secrets file (default .env)
kind-up:
	./scripts/kind-up.sh

kind-deploy:
	./scripts/kind-deploy.sh

kind-smoke:
	./scripts/smoke.sh http://esp.localhost:8088 http://auth.esp.localhost:8088 kind

kind-down:
	kind delete cluster --name esp

# Offline chart gate shared by `make` and CI; pipefail (this target only) fails the gate when the render fails.
chart-check: SHELL := /bin/bash
chart-check: .SHELLFLAGS := -o pipefail -ec
chart-check:
	helm dependency build deploy/helm/esp
	helm lint deploy/helm/esp $(CHART_FLAGS)
	helm template esp deploy/helm/esp $(CHART_FLAGS) | kubeconform -strict -ignore-missing-schemas -summary | tee /dev/stderr | grep -v 'Summary: 0 resource' >/dev/null

# Tilt inner loop on kind; needs `make kind-up` once. Pinned so it can never touch another cluster.
# `tilt down` uninstalls the whole esp release, databases included; rerun `make kind-deploy` after.
dev:
	tilt up --context kind-esp
