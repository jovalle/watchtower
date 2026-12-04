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

# Run web tests or exercise Watch Together on two physical devices.
[positional-arguments]
test target="web" *args:
    #!/bin/sh
    set -eu
    target=$1
    shift
    case "$target" in
        web) exec bun run --cwd apps/web test "$@" ;;
        physical) exec python3 apps/android/scripts/physical/suite.py "$@" ;;
        remote)
            PYTHONPATH=apps/android/remote python3 -m unittest discover -s apps/android/remote/test -p automation.py
            exec python3 apps/android/remote/manage.py test "$@"
            ;;
        *) printf 'Unknown test target: %s\n' "$target" >&2; exit 2 ;;
    esac

# Build the production web app.
build:
    bun run --cwd apps/web build

# Deploy Watchtower* (debug) to a Shield or phone. Example: just deploy phone --launch
[positional-arguments]
deploy target *args:
    #!/usr/bin/env bash
    case "$1" in
        shield)
            shift
            exec bash apps/android/scripts/shield/deploy.sh "$@"
            ;;
        phone)
            shift
            exec bash apps/android/scripts/phone/deploy.sh "$@"
            ;;
        remote)
            shift
            exec python3 apps/android/remote/manage.py deploy "$@"
            ;;
        *)
            printf 'Unknown deployment target: %s\n' "$1" >&2
            exit 2
            ;;
    esac

# Provision the remote shortcuts on both TVs from an authorized controller.
[positional-arguments]
configure target *args:
    #!/bin/sh
    set -eu
    target=$1
    shift
    case "$target" in
        remote) exec ansible-playbook -i localhost, apps/android/ansible/remote.yaml "$@" ;;
        *) printf 'Unknown configuration target: %s\n' "$target" >&2; exit 2 ;;
    esac

# Build and launch the debug app on the Google TV emulator.
emulate:
    bash apps/android/scripts/emulator/deploy.sh

# Serve the production build (run just build first; no live reload).
start:
    bun run --cwd apps/web start

# Preview release notes with git-cliff. Example: just release-notes --latest
release-notes *args="--unreleased --bump":
    GITHUB_TOKEN="${GITHUB_TOKEN:-$(gh auth token 2>/dev/null)}" bunx git-cliff@2.14.2 --strip header {{ args }}
