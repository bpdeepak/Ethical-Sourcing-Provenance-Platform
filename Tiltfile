# Inner loop for the kind cluster: `make dev`. Secrets come from ${ENV_FILE:-.env}.
# Tilt auto-allows every kind-* context, so check the exact one before anything else.
if k8s_context() != 'kind-esp':
    fail("refusing to run against context '%s': only 'kind-esp' is allowed (make dev pins it)" % k8s_context())

load('ext://helm_resource', 'helm_resource')

SERVICES = ['supplier', 'provenance', 'compliance', 'notification', 'gateway']
ROOT = os.getcwd()
CHART = ROOT + '/deploy/helm/esp'

# Dockerfile COPY inputs; settings.gradle.kts only includes modules that exist, so one service dir is enough.
SHARED_INPUTS = ['gradlew', 'settings.gradle.kts', 'gradle.properties', 'gradle', 'build-logic', 'libs']

for svc in SERVICES:
    docker_build(
        'esp/' + svc,
        '.',
        dockerfile='deploy/docker/java-service.Dockerfile',
        build_args={'SERVICE': svc},
        only=SHARED_INPUTS + ['services/' + svc],
        ignore=['**/build', '**/.gradle'],
    )

# Root filesystem is read-only on kind, so frontend edits rebuild the image instead of syncing dist/.
docker_build(
    'esp/frontend',
    '.',
    dockerfile='deploy/docker/frontend.Dockerfile',
    only=['frontend', 'deploy/docker/frontend.Dockerfile', 'deploy/docker/frontend-nginx.conf', 'deploy/docker/frontend-entrypoint.sh'],
    ignore=['frontend/node_modules', 'frontend/dist'],
)

local_resource(
    'secrets',
    cmd='./scripts/kind-secrets.sh',
    deps=[os.getenv('ENV_FILE', '.env')],
    labels=['setup'],
)

local_resource(
    'helm-deps',
    cmd='helm dependency build deploy/helm/esp >/dev/null',
    deps=['deploy/helm/service', 'deploy/helm/esp/Chart.yaml'],
    ignore=['deploy/helm/esp/charts'],
    labels=['setup'],
)

# local() reads are not watched, so watch the files to reload the Tiltfile when they change.
watch_file('scripts/chart-flags.sh')
watch_file('deploy/config/common.env')
watch_file('deploy/config/env/kind.env')
# Same checksum as kind-deploy.sh: rolls pods when the shared env files change.
shared_sum = str(local(
    '{ cat deploy/config/common.env deploy/config/env/kind.env; echo "full=${KIND_FULL:-0}"; } | sha256sum | cut -c1-16',
    quiet=True,
)).strip()

flags = str(local('./scripts/chart-flags.sh ' + ROOT, quiet=True)).strip().split('\n')
for svc in SERVICES:
    flags.append('--set-string=%s.podAnnotations.sharedConfig=%s' % (svc, shared_sum))
flags.append('--set-string=frontend.podAnnotations.sharedConfig=' + shared_sum)

# Reuses the `esp` release that kind-deploy.sh installs, so `make kind-deploy` keeps working afterwards.
helm_resource(
    'esp',
    CHART,
    release_name='esp',
    namespace='esp',
    flags=flags,
    deps=[
        'deploy/helm/esp/Chart.yaml',
        'deploy/helm/esp/values.yaml',
        'deploy/helm/esp/templates',
        'deploy/helm/service',
        'deploy/config',
        'deploy/keycloak/realm-esp.json',
    ],
    image_deps=['esp/' + s for s in SERVICES + ['frontend']],
    image_keys=[(s + '.image.repository', s + '.image.tag') for s in SERVICES + ['frontend']],
    resource_deps=['secrets', 'helm-deps'],
    labels=['platform'],
)

local_resource(
    'smoke',
    cmd='./scripts/smoke.sh http://esp.localhost:8088 http://auth.esp.localhost:8088 kind',
    resource_deps=['esp'],
    trigger_mode=TRIGGER_MODE_MANUAL,
    auto_init=False,
    labels=['verify'],
)
