CHART_FILES := --set-file config.common=deploy/config/common.env --set-file config.env=deploy/config/env/kind.env \
	--set-file gateway.config.service=deploy/config/gateway.env --set-file supplier.config.service=deploy/config/supplier.env

# Put pinned CLI tools (.tools/bin) first on PATH for every recipe
export PATH := $(CURDIR)/.tools/bin:$(PATH)

.PHONY: tools test infra-up up up-full smoke logs down token kind-up kind-deploy kind-smoke kind-down dev chart-check

tools:
	./scripts/tools.sh

test:
	./gradlew check

# Core infrastructure only; use `docker compose --profile full up -d --wait` for Grafana/OTel
infra-up:
	docker compose up -d --wait

# Whole stack (infra + gateway + supplier); .env is created from the template on first run
up:
	cp -n .env.example .env || true
	docker compose up -d --build --wait

# Adds Grafana/Tempo and turns on OTel export in the services
up-full:
	cp -n .env.example .env || true
	ESP_OTEL_ENABLED=true docker compose --profile full up -d --build --wait

smoke:
	./scripts/smoke.sh http://localhost:$${GATEWAY_HOST_PORT:-8080} http://localhost:$${KEYCLOAK_HOST_PORT:-8180}

logs:
	docker compose logs -f --tail=100

down:
	docker compose down -v

# Usage: make token TOKEN_USER=officer@demo.esp
token:
	@./scripts/get-token.sh "$(TOKEN_USER)"

# kind: ENV_FILE=<path> overrides the secrets file (default .env)
kind-up:
	./scripts/kind-up.sh

kind-deploy:
	./scripts/kind-deploy.sh

kind-smoke:
	./scripts/smoke.sh http://esp.localhost:8088 http://auth.esp.localhost:8088

kind-down:
	kind delete cluster --name esp

# Offline chart gate shared by `make` and CI; --set-file flags mirror kind-deploy.sh (required values).
chart-check:
	helm dependency build deploy/helm/esp
	helm lint deploy/helm/esp --set-file keycloak.realm=deploy/keycloak/realm-esp.json $(CHART_FILES)
	helm template esp deploy/helm/esp --set-file keycloak.realm=deploy/keycloak/realm-esp.json $(CHART_FILES) \
		| kubeconform -strict -ignore-missing-schemas -summary

# Tilt inner loop on kind; needs `make kind-up` once. Pinned so it can never touch another cluster.
# `tilt down` uninstalls the whole esp release, databases included; rerun `make kind-deploy` after.
dev:
	tilt up --context kind-esp
