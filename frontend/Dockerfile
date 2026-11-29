# syntax=docker/dockerfile:1
# Build context: frontend/   docker build -t chipta-web frontend

# ---- build: install exact versions from package-lock.json, check and build ----
FROM node:26.13-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY . .
# the image is built only from code that passes the same checks as CI
RUN npm run lint && npm test && npm run build

# ---- runtime: unprivileged nginx serving the static files ----
FROM nginxinc/nginx-unprivileged:1.27-alpine
# the image turns /etc/nginx/templates/*.template into conf.d/*.conf at start (envsubst)
ENV API_UPSTREAM=api-gateway:8080 \
    DNS_RESOLVER=127.0.0.11
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --retries=5 CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
