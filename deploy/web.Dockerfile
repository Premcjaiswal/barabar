# The public face of Barabar: Nginx serving the built web app and passing /api to the backend.
# Built from the repository root:
#   docker build -f deploy/web.Dockerfile -t barabar-web .

FROM node:24-alpine AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
# Reads frontend/.env.production (public settings only, such as the contact address).
RUN npm run build

FROM nginx:1.28-alpine
RUN apk add --no-cache openssl
# The stock default site would answer on port 80 beside ours.
RUN rm /etc/nginx/conf.d/default.conf
COPY deploy/nginx/barabar.conf.template /etc/nginx/templates/barabar.conf.template
COPY deploy/nginx/security-headers.conf deploy/nginx/transport-headers.conf /etc/nginx/snippets/
COPY deploy/nginx/use-certificate.sh /usr/local/bin/use-certificate.sh
COPY deploy/nginx/40-certificate.sh /docker-entrypoint.d/40-certificate.sh
RUN chmod +x /usr/local/bin/use-certificate.sh /docker-entrypoint.d/40-certificate.sh
COPY --from=build /build/dist /usr/share/nginx/html
# Only DOMAIN is filled into the template; Nginx's own $variables are left alone.
ENV NGINX_ENVSUBST_FILTER=DOMAIN
EXPOSE 80 443
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD wget --quiet --spider http://127.0.0.1:8081/healthz || exit 1
