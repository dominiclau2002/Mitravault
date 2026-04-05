FROM grafana/k6:0.51.0

COPY stress-test.js /scripts/stress-test.js

# Default env vars — mirrors the ECS Fargate task configuration.
# Override at runtime with -e flags (see usage below).
#
# Local mode (default): hits the Cognito simulator + client service on the Docker host.
# AWS mode: set K6_COGNITO_CLIENT_ID, K6_COGNITO_USER_PASSWORD, and K6_CLIENT_BASE_URL.
ENV K6_CLIENT_BASE_URL=http://host.docker.internal:8080 \
    K6_AUTH_BASE_URL=http://host.docker.internal:9999 \
    K6_COGNITO_REGION=ap-southeast-1

# k6 output backend — same default as the ECS task (JSON to stdout).
#   ECS / standalone:  K6_OUT=json=/dev/stdout  (default)
#   Local Prometheus:  K6_OUT=experimental-prometheus-rw
#                      K6_PROMETHEUS_RW_SERVER_URL=http://prometheus:9090/api/v1/write
ENV K6_OUT=json=/dev/stdout

# Usage:
#   Local (default — requires client-service + cognito-simulator on host):
#     docker build -t k6-stress ./k6
#     docker run --rm k6-stress
#
#   Local with Prometheus/Grafana dashboard (requires docker-compose.yml stack running):
#     docker run --rm --network k6_default \
#       -e K6_OUT=experimental-prometheus-rw \
#       -e K6_PROMETHEUS_RW_SERVER_URL=http://prometheus:9090/api/v1/write \
#       k6-stress
#
#   AWS:
#     docker run --rm \
#       -e K6_CLIENT_BASE_URL=https://itsag1t2.com \
#       -e K6_COGNITO_CLIENT_ID=<client-id> \
#       -e K6_COGNITO_USER_PASSWORD=<password> \
#       k6-stress

ENTRYPOINT ["k6", "run", "/scripts/stress-test.js"]
