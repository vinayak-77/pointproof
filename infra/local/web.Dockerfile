# web for the app on localhost. Build context: the repository root.
FROM node:22-slim
WORKDIR /web
ENV NEXT_TELEMETRY_DISABLED=1
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web ./
RUN npm run build
# Next writes its page cache here while it runs.
RUN chown -R node:node .next
USER node
CMD ["npm", "start"]
