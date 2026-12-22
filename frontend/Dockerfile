# syntax=docker/dockerfile:1

# ---------- dependency installation layer ----------
FROM node:22-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json* ./
RUN if [ -f package-lock.json ]; then npm ci --no-audit --no-fund; else npm install --no-audit --no-fund; fi

# ---------- test stage: used by `docker compose run --rm frontend-test` ----------
FROM deps AS test
COPY . .
ENV CI=true
CMD ["npm", "run", "test:run"]

# ---------- development stage: Vite dev server with hot reload (polling) ----------
FROM deps AS dev
COPY . .
ENV CHOKIDAR_USEPOLLING=true
EXPOSE 5173
CMD ["npm", "run", "dev", "--", "--host", "0.0.0.0", "--port", "5173"]

# ---------- production build stage (static assets served by any web server / CDN) ----------
FROM deps AS build
COPY . .
RUN npm run build

FROM nginx:1.27-alpine AS prod
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
