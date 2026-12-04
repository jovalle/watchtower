# syntax=docker/dockerfile:1

# ----------------------------------------
# Stage 1: Dependencies (use Bun for fast installs)
# ----------------------------------------
FROM oven/bun:1-alpine AS deps

WORKDIR /app

# Install production dependencies
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile --production --ignore-scripts

# ----------------------------------------
# Stage 2: Builder (use Bun for fast builds)
# ----------------------------------------
FROM oven/bun:1-alpine AS builder

WORKDIR /app

# Install all dependencies (including dev) for build
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile

# Copy source and build
COPY . .
RUN bun run build

# ----------------------------------------
# Stage 3: Production Runner (use Node.js for compatibility)
# ----------------------------------------
FROM node:26-alpine AS runner

WORKDIR /app

# Create non-root user for security
RUN addgroup --system --gid 1001 nodejs && \
    adduser --system --uid 1001 remix && \
    mkdir -p /data && chown remix:nodejs /data

# Set production environment
ARG WATCHTOWER_RELEASE_CHANNEL=iterative
ENV NODE_ENV=production
ENV WATCHTOWER_RELEASE_CHANNEL=${WATCHTOWER_RELEASE_CHANNEL}
ENV PORT=9001
ENV HOST=0.0.0.0

# Copy built application with correct ownership
COPY --from=builder --chown=remix:nodejs /app/build ./build
COPY --from=builder --chown=remix:nodejs /app/public ./public
COPY --from=builder --chown=remix:nodejs /app/package.json ./package.json
COPY --from=builder --chown=remix:nodejs /app/server.ts ./server.ts
COPY --from=builder --chown=remix:nodejs /app/app/lib/native/client-ip.server.ts ./app/lib/native/client-ip.server.ts
COPY --from=builder --chown=remix:nodejs /app/app/lib/response-stream.server.ts ./app/lib/response-stream.server.ts
COPY --from=deps --chown=remix:nodejs /app/node_modules ./node_modules

# Switch to non-root user
USER remix

# Expose port
EXPOSE 9001

# Health check
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:9001/ || exit 1

# Start the application
CMD ["npm", "run", "start"]
