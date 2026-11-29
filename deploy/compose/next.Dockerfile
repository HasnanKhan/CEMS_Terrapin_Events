FROM node:22-bookworm-slim AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY app/ app/
COPY lib/ lib/
COPY next.config.mjs proxy.js ./
RUN npm run build && npm prune --omit=dev

FROM node:22-bookworm-slim
WORKDIR /app
ENV NODE_ENV=production
COPY --from=build --chown=node:node /app/node_modules/ node_modules/
COPY --from=build --chown=node:node /app/.next/ .next/
COPY --chown=node:node package.json next.config.mjs ./
COPY --chown=node:node lib/ lib/
COPY --chown=node:node scripts/setup.mjs scripts/setup.mjs
USER node
EXPOSE 3000
CMD ["npm", "run", "start", "--", "--hostname", "0.0.0.0"]
