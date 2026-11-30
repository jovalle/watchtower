.PHONY: help install sync dev build start lint lint-fix typecheck test test-watch test-coverage \
        check ci compose clean

# Default target
.DEFAULT_GOAL := help

WEB := apps/web

## help: Show this help message
help:
	@echo "Usage: make [target]"
	@echo ""
	@echo "Targets:"
	@grep -E '^## ' $(MAKEFILE_LIST) | sed 's/## /  /'

## install: Install dependencies
install:
	cd $(WEB) && bun install

## sync: Sync lockfile with package.json (silent if no changes)
sync:
	@cd $(WEB) && bun install --silent

## dev: Start development server
dev:
	cd $(WEB) && bun run dev

## build: Build the application
build:
	cd $(WEB) && bun run build

## start: Start production server
start:
	cd $(WEB) && bun run start

## lint: Run ESLint
lint:
	cd $(WEB) && bun run lint

## lint-fix: Run ESLint with auto-fix
lint-fix:
	cd $(WEB) && bun run lint --fix

## typecheck: Run TypeScript type checking
typecheck:
	cd $(WEB) && bun run typecheck

## test: Run tests
test:
	cd $(WEB) && bun run test

## test-watch: Run tests in watch mode
test-watch:
	cd $(WEB) && bun run test:watch

## test-coverage: Run tests with coverage
test-coverage:
	cd $(WEB) && bun run test:coverage

## check: Run all checks (lint, typecheck, test)
check: lint typecheck test

## ci: Run CI pipeline locally (frozen lockfile + all checks)
ci:
	cd $(WEB) && bun install --frozen-lockfile
	$(MAKE) check

## compose: Build and run with Docker Compose
compose: sync
	cd $(WEB) && docker compose up --build

## clean: Clean build artifacts and caches
clean:
	cd $(WEB) && rm -rf build .cache node_modules/.cache
