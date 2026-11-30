# Show local development commands.
default:
    @just --list

# Run Remix/Vite with live reload. Example: just serve 9021
# An occupied port fails instead of silently changing the login origin.
serve port="9001" host="127.0.0.1":
    bun run --cwd apps/web dev --host {{ quote(host) }} --port {{ quote(port) }} --strictPort

# Run the same lint, type, and test checks as CI.
check:
    bun run --cwd apps/web lint
    bun run --cwd apps/web typecheck
    bun run --cwd apps/web test

# Run the test suite once.
test:
    bun run --cwd apps/web test

# Build the production web app.
build:
    bun run --cwd apps/web build

# Serve the production build (run just build first; no live reload).
start:
    bun run --cwd apps/web start

# Preview release notes with git-cliff. Example: just release-notes --latest
release-notes *args="--unreleased --bump":
    GITHUB_TOKEN="${GITHUB_TOKEN:-$(gh auth token 2>/dev/null)}" bunx git-cliff@2.14.2 --strip header {{ args }}
