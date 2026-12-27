FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.30-alpine
# At startup, the image puts the value of ALLOW_HTTP into the template (NFR-13).
ENV ALLOW_HTTP=false NGINX_ENVSUBST_FILTER=^ALLOW_HTTP$
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /build/dist /usr/share/nginx/html
EXPOSE 80
