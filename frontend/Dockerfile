FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json* ./
# The lockfile generated on Windows pins win32-only optional deps (rollup/oxc),
# which npm rejects on linux. Resolve fresh inside the image instead.
RUN rm -f package-lock.json && npm install --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
COPY --from=build /src/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
