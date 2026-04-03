FROM node:20-alpine
WORKDIR /app
COPY --chown=node:node package*.json ./
RUN npm ci --omit=dev
COPY --chown=node:node server.js ./
RUN chown -R node:node /app
EXPOSE 9999
ENV PORT=9999 HOST=0.0.0.0
USER node
HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD wget -qO- http://127.0.0.1:9999/health > /dev/null || exit 1
CMD ["node", "server.js"]
