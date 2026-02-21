FROM node:20-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev
COPY server.js private.pem public.pem ./
EXPOSE 9999
ENV PORT=9999 HOST=0.0.0.0
CMD ["node", "server.js"]
