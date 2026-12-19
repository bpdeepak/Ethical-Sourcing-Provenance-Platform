# syntax=docker/dockerfile:1
# Build: docker build -f deploy/docker/frontend.Dockerfile -t esp/frontend:latest .
FROM node:25-alpine AS build
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY frontend/ ./
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.29-alpine
COPY deploy/docker/frontend-security-headers.conf /etc/nginx/esp-security-headers.conf
COPY deploy/docker/frontend-nginx.conf /etc/nginx/conf.d/default.conf
COPY deploy/docker/frontend-entrypoint.sh /docker-entrypoint.d/40-esp-runtime.sh
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 8080
